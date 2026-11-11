from flask import Flask, request, jsonify
import tempfile
import subprocess
import os
import requests
import json
import time
from datetime import date
from pathlib import Path

# Cloud Run uses the bundled local models. Avoid a network source check at startup.
os.environ.setdefault("DISABLE_MODEL_SOURCE_CHECK", "True")

from paddleocr import PaddleOCR
from PIL import Image, ImageOps, UnidentifiedImageError
from werkzeug.utils import secure_filename
from ocr.postprocessing import MedicinePostProcessor

app = Flask(__name__)
app.json.ensure_ascii = False

OPENAI_API_KEY = os.getenv("OPENAI_API_KEY")
MINDLOGIC_API_KEY = os.getenv("MINDLOGIC_API_KEY")

PROMPT_PATH = Path(__file__).parent / "medical_summary_prompt.txt"
with open(PROMPT_PATH, "r", encoding="utf-8") as file:
    PROMPT_TEMPLATE = file.read()

# OCR 모델 경로
OCR_DIR = Path(__file__).parent / "ocr"
DET_MODEL_DIR = OCR_DIR / "det"
REC_MODEL_DIR = OCR_DIR / "model"
DRUG_DATA_PATH = OCR_DIR / "drug_data.json"
OCR_MAX_LONG_EDGE = 2000
OCR_JPEG_QUALITY = 90

# OCR 엔진 초기화

ocr_engine = PaddleOCR(
    text_detection_model_name="PP-OCRv5_server_det",
    text_detection_model_dir=str(DET_MODEL_DIR),
    text_recognition_model_name="korean_PP-OCRv5_mobile_rec",
    text_recognition_model_dir=str(REC_MODEL_DIR),
    use_doc_orientation_classify=False,
    use_doc_unwarping=False,
    use_textline_orientation=False,
    # Cloud Run is CPU-only. Do not initialize GPU-oriented HPI/TensorRT engines.
    enable_hpi=False,
    use_tensorrt=False,
    # The detector itself resizes to this long edge; keeping it bounded prevents
    # oversized inference buffers while preserving readable medicine-bag text.
    text_det_limit_side_len=960,
    text_det_limit_type="max",
    text_recognition_batch_size=1,
    enable_mkldnn=False,
    device="gpu:0"
)

# PaddleOCR 내부 Detection / Recognition 모델 실행 시간 측정
class TimedModelProxy:
    """PaddleX 모델 호출의 generator 소비까지 포함해 실제 실행 시간을 측정한다."""

    def __init__(self, model, stage_name):
        self._model = model
        self._stage_name = stage_name

    def __getattr__(self, name):
        return getattr(self._model, name)

    def __call__(self, *args, **kwargs):
        started_at = time.perf_counter()
        input_count = len(args[0]) if args and hasattr(args[0], "__len__") else -1
        output_count = 0
        detected_box_count = 0

        try:
            model_outputs = self._model(*args, **kwargs)

            def timed_outputs():
                nonlocal output_count, detected_box_count
                try:
                    for item in model_outputs:
                        output_count += 1
                        if self._stage_name == "Detection" and isinstance(item, dict):
                            polygons = item.get("dt_polys")
                            if polygons is not None:
                                detected_box_count += len(polygons)
                        yield item
                finally:
                    elapsed = time.perf_counter() - started_at
                    if self._stage_name == "Detection":
                        app.logger.info(
                            "[TIME] Detection model: %.2fs; images=%s; boxes=%s; batches=%s",
                            elapsed, input_count, detected_box_count, output_count,
                        )
                    else:
                        app.logger.info(
                            "[TIME] Recognition model: %.2fs; crops=%s; results=%s",
                            elapsed, input_count, output_count,
                        )

            return timed_outputs()
        except Exception:
            app.logger.exception(
                "[TIME] %s model failed after %.2fs",
                self._stage_name,
                time.perf_counter() - started_at,
            )
            raise


def _find_ocr_pipelines(root, max_depth=12):
    """PaddleOCR wrapper graph에서 OCR pipeline 인스턴스를 모두 찾는다."""
    visited = set()
    found = []
    queue = [(root, 0)]

    while queue:
        obj, depth = queue.pop(0)
        if obj is None or id(obj) in visited:
            continue
        visited.add(id(obj))

        if hasattr(obj, "text_det_model") and hasattr(obj, "text_rec_model"):
            found.append(obj)
        if depth >= max_depth:
            continue

        try:
            values = getattr(obj, "__dict__", {}).values()
        except Exception:
            continue

        for value in values:
            if isinstance(value, dict):
                queue.extend(
                    (item, depth + 1)
                    for item in value.values()
                    if hasattr(item, "__dict__")
                )
            elif isinstance(value, (list, tuple)):
                queue.extend(
                    (item, depth + 1)
                    for item in value
                    if hasattr(item, "__dict__")
                )
            elif hasattr(value, "__dict__"):
                queue.append((value, depth + 1))

    return found


def install_ocr_stage_timers(ocr):
    # PaddleOCR 3의 wrapper 안에 실제 predict에 사용되는 pipeline이
    # 여러 겹/여러 인스턴스로 존재할 수 있으므로 첫 번째만 선택하지 않는다.
    pipelines = _find_ocr_pipelines(ocr)
    if not pipelines:
        app.logger.warning(
            "[TIME] Could not locate PaddleX OCR pipeline internals; "
            "Detection/Recognition timers were not installed."
        )
        return False

    installed = 0
    for index, pipeline in enumerate(pipelines):
        try:
            if not isinstance(pipeline.text_det_model, TimedModelProxy):
                pipeline.text_det_model = TimedModelProxy(
                    pipeline.text_det_model, f"Detection[pipeline={index}]"
                )
            if not isinstance(pipeline.text_rec_model, TimedModelProxy):
                pipeline.text_rec_model = TimedModelProxy(
                    pipeline.text_rec_model, f"Recognition[pipeline={index}]"
                )
            installed += 1
            app.logger.info(
                "[TIME] OCR stage timer attached: pipeline_index=%s object_id=%s",
                index, id(pipeline),
            )
        except Exception:
            app.logger.exception(
                "[TIME] Failed to attach OCR stage timer: pipeline_index=%s", index
            )

    app.logger.info(
        "[TIME] OCR stage timer installation complete: pipelines=%s", installed
    )
    return installed > 0


# 후처리 객체 초기화
medicine_processor = MedicinePostProcessor(DRUG_DATA_PATH)


def prepare_ocr_image(image_path, tmpdir):
    """Validate an upload and create a normalized OCR input only when needed."""
    original_bytes = os.path.getsize(image_path)

    try:
        with Image.open(image_path) as source:
            source.load()  # Force decoding now so corrupt/truncated files fail before OCR.
            original_size = source.size
            orientation = source.getexif().get(274, 1)

            if original_size[0] * original_size[1] > 40_000_000:
                raise ValueError("image dimensions are too large")

            needs_orientation_fix = orientation not in (1, None)
            needs_resize = max(original_size) > OCR_MAX_LONG_EDGE

            if not needs_orientation_fix and not needs_resize:
                app.logger.info(
                    "OCR input unchanged: %sx%s, %s bytes, estimated decoded memory %.1f MiB",
                    *original_size,
                    original_bytes,
                    (original_size[0] * original_size[1] * 3) / (1024 * 1024),
                )
                return image_path, *original_size

            normalized = ImageOps.exif_transpose(source)
            if max(normalized.size) > OCR_MAX_LONG_EDGE:
                normalized.thumbnail(
                    (OCR_MAX_LONG_EDGE, OCR_MAX_LONG_EDGE),
                    Image.Resampling.LANCZOS,
                )

            if normalized.mode in ("RGBA", "LA"):
                background = Image.new("RGB", normalized.size, "white")
                alpha = normalized.getchannel("A")
                background.paste(normalized.convert("RGB"), mask=alpha)
                normalized = background
            elif normalized.mode != "RGB":
                normalized = normalized.convert("RGB")

            ocr_image_path = os.path.join(tmpdir, "medicine_bag_ocr.jpg")
            normalized.save(
                ocr_image_path,
                format="JPEG",
                quality=OCR_JPEG_QUALITY,
                optimize=True,
            )
            normalized_size = normalized.size
    except (UnidentifiedImageError, OSError, ValueError) as error:
        raise ValueError(f"invalid image: {error}") from error

    normalized_bytes = os.path.getsize(ocr_image_path)
    app.logger.info(
        "OCR input normalized: %sx%s (%s bytes, %.1f MiB decoded) -> "
        "%sx%s (%s bytes, %.1f MiB decoded)",
        *original_size,
        original_bytes,
        (original_size[0] * original_size[1] * 3) / (1024 * 1024),
        *normalized_size,
        normalized_bytes,
        (normalized_size[0] * normalized_size[1] * 3) / (1024 * 1024),
    )
    return ocr_image_path, *normalized_size


def convert_to_wav(input_path, output_path):
    subprocess.run([
        "ffmpeg",
        "-y",
        "-i", input_path,
        "-ar", "16000",
        "-ac", "1",
        output_path
    ], check=True)

def call_stt(file_path):
    url = "https://api.openai.com/v1/audio/transcriptions"

    with open(file_path, "rb") as f:
        response = requests.post(
            url,
            headers={
                "Authorization": f"Bearer {OPENAI_API_KEY}"
            },
            files={
                "file": f
            },
            data = {
                "model": (None, "gpt-4o-mini-transcribe")
            },
            timeout = 120
        )

    return response.json()

def analyze_text(text):
    url = "https://factchat-cloud.mindlogic.ai/v1/gateway/chat/completions/"

    headers = {
        "Authorization": f"Bearer {MINDLOGIC_API_KEY}",
        "Content-Type": "application/json"
    }

    today = date.today().isoformat()

    prompt = (
        f"기준일: {today}\n\n"
        + PROMPT_TEMPLATE
    )

    data = {
        "model": "gpt-5.4",
        "messages": [
            {"role": "system", "content": prompt},
            {"role": "user", "content": text}
        ]
    }

    response = requests.post(url, headers=headers, json=data, timeout=120)

    result = response.json()

    if "choices" not in result:
        return {
            "error": "GPT API failed",
            "raw": result
        }
    
    content = result["choices"][0]["message"]["content"].strip()

    if content.startswith("```"):
        content = content.replace("```json", "").replace("```", "").strip()

    content = content.strip()

    try:
        return json.loads(content)
    except:
        return {
            "error": "JSON parsing failed",
            "raw": content
        }


@app.route("/stt", methods=["POST"])

def stt():   

    if "file" not in request.files:
        return jsonify({"error": "no file"}), 400

    file = request.files["file"]

    # 임시 저장
    with tempfile.TemporaryDirectory() as tmpdir:
        input_path = os.path.join(tmpdir, "input_audio")
        wav_path = os.path.join(tmpdir, "audio.wav")

        file.save(input_path)

        try:
            # 1. wav 변환
            convert_to_wav(input_path, wav_path)

            # 2. STT 호출
            result = call_stt(wav_path)

            if "text" not in result:
                return jsonify({
                    "error": "STT failed",
                    "detail": result
                }), 500
            
            text = result["text"]

            analyzed = analyze_text(text)

            return jsonify({
                "transcript": text,
                "analysis": analyzed
            })

        except subprocess.CalledProcessError:
            return jsonify({"error": "ffmpeg convert failed"}), 500
        except Exception as e:
            return jsonify({"error": str(e)}), 500

@app.route("/medicine-ocr", methods=["POST"])
def medicine_ocr():

    request_started_at = time.perf_counter()

    if "file" not in request.files:
        app.logger.warning(
            "[TIME] Medicine OCR rejected: no file; total=%.2fs",
            time.perf_counter() - request_started_at,
        )
        return jsonify({"error": "no file"}), 400

    file = request.files["file"]

    if not file.filename:
        app.logger.warning(
            "[TIME] Medicine OCR rejected: empty filename; total=%.2fs",
            time.perf_counter() - request_started_at,
        )
        return jsonify({"error": "empty filename"}), 400

    # 이미지 확장자 확인
    suffix = Path(secure_filename(file.filename)).suffix.lower()

    if suffix not in [".jpg", ".jpeg", ".png", ".bmp", ".webp"]:
        app.logger.warning(
            "[TIME] Medicine OCR rejected: unsupported format=%s; total=%.2fs",
            suffix,
            time.perf_counter() - request_started_at,
        )
        return jsonify({"error": "unsupported image format"}), 400

    try:
        with tempfile.TemporaryDirectory() as tmpdir:

            # 1. 업로드 파일 저장 시간 측정
            upload_started_at = time.perf_counter()
            image_path = os.path.join(tmpdir, f"medicine_bag{suffix}")
            file.save(image_path)
            upload_time = time.perf_counter() - upload_started_at
            image_bytes = os.path.getsize(image_path)

            app.logger.info(
                "[TIME] Upload save: %.2fs; file=%s; size=%s bytes",
                upload_time,
                file.filename,
                image_bytes,
            )

            # 2. 이미지 전처리 시간 측정
            preprocess_started_at = time.perf_counter()
            ocr_image_path, image_width, image_height = prepare_ocr_image(
                image_path, tmpdir
            )
            preprocess_time = time.perf_counter() - preprocess_started_at

            app.logger.info(
                "[TIME] Image preprocessing: %.2fs; input=%sx%s",
                preprocess_time,
                image_width,
                image_height,
            )

            # 3. PaddleOCR 추론 시간 측정
            inference_started_at = time.perf_counter()
            ocr_results = ocr_engine.predict(ocr_image_path)
            inference_time = time.perf_counter() - inference_started_at

            app.logger.info(
                "[TIME] PaddleOCR total inference (Detection + Recognition + pipeline overhead): %.2fs",
                inference_time,
            )

            if not ocr_results:
                app.logger.warning(
                    "[TIME] PaddleOCR returned no results; total=%.2fs",
                    time.perf_counter() - request_started_at,
                )
                return jsonify({"error": "OCR failed"}), 500

            # 4. OCR 결과 추출/변환 시간 측정
            extraction_started_at = time.perf_counter()
            ocr_data = ocr_results[0].json["res"]
            extraction_time = time.perf_counter() - extraction_started_at

            app.logger.info(
                "[TIME] OCR result extraction: %.2fs",
                extraction_time,
            )

            # 5. 약품 데이터 후처리 시간 측정
            postprocess_started_at = time.perf_counter()
            medicines = medicine_processor.process(
                ocr_result=ocr_data,
                image_width=image_width,
                image_height=image_height
            )
            postprocess_time = time.perf_counter() - postprocess_started_at

            app.logger.info(
                "[TIME] Postprocessing: %.2fs; medicines=%s",
                postprocess_time,
                len(medicines),
            )

            # 6. 요청 전체 소요 시간
            total_time = time.perf_counter() - request_started_at
            app.logger.info(
                "[TIME] Medicine OCR breakdown: upload=%.2fs, "
                "preprocess=%.2fs, inference=%.2fs, extraction=%.2fs, "
                "postprocess=%.2fs, total=%.2fs",
                upload_time,
                preprocess_time,
                inference_time,
                extraction_time,
                postprocess_time,
                total_time,
            )

            # 7. 결과 반환
            return jsonify({
                "medicines": medicines
            })

    except ValueError as e:
        app.logger.warning(
            "Medicine OCR rejected image: %s; total=%.2fs",
            e,
            time.perf_counter() - request_started_at,
        )
        return jsonify({"error": str(e)}), 400
    except Exception as e:
        app.logger.exception(
            "Medicine OCR failed; total=%.2fs",
            time.perf_counter() - request_started_at,
        )
        return jsonify({"error": str(e)}), 500


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)
