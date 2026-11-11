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
    device="cpu"
)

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
        return jsonify({"error": "no file"}), 400

    file = request.files["file"]

    if not file.filename:
        return jsonify({"error": "empty filename"}), 400

    # 이미지 확장자 확인
    suffix = Path(secure_filename(file.filename)).suffix.lower()

    if suffix not in [".jpg", ".jpeg", ".png", ".bmp", ".webp"]:
        return jsonify({"error": "unsupported image format"}), 400

    try:
        with tempfile.TemporaryDirectory() as tmpdir:

            # 1. 이미지 임시 저장
            image_path = os.path.join(tmpdir, f"medicine_bag{suffix}")
            file.save(image_path)
            app.logger.info(
                "Medicine OCR upload received: file=%s, %s bytes in %.2fs",
                file.filename,
                os.path.getsize(image_path),
                time.perf_counter() - request_started_at,
            )

            # 2. 이미지 크기 확인
            ocr_image_path, image_width, image_height = prepare_ocr_image(
                image_path, tmpdir
            )
            app.logger.info(
                "Medicine OCR preprocessing finished in %.2fs; input=%sx%s",
                time.perf_counter() - request_started_at,
                image_width,
                image_height,
            )

            # 3. OCR 실행
            ocr_results = ocr_engine.predict(ocr_image_path)
            app.logger.info(
                "Medicine OCR model finished in %.2fs",
                time.perf_counter() - request_started_at,
            )


            if not ocr_results:
                return jsonify({"error": "OCR failed"}), 500

            ocr_data = ocr_results[0].json["res"]

            # 4. 후처리
            medicines = medicine_processor.process(
                ocr_result=ocr_data,
                image_width=image_width,
                image_height=image_height
            )
            app.logger.info(
                "Medicine OCR request finished in %.2fs; medicines=%s",
                time.perf_counter() - request_started_at,
                len(medicines),
            )

            # 5. 결과 반환
            return jsonify({
                "medicines": medicines
            })

    except ValueError as e:
        app.logger.warning("Medicine OCR rejected image: %s", e)
        return jsonify({"error": str(e)}), 400
    except Exception as e:
        app.logger.exception("Medicine OCR failed")
        return jsonify({"error": str(e)}), 500


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)
