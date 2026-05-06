from flask import Flask, request, jsonify
import whisper
import tempfile
import os

app = Flask(__name__)

# 모델 로드 (처음 1번만)
model = whisper.load_model("base")

@app.route("/stt", methods=["POST"])
def stt():
    if "file" not in request.files:
        return jsonify({"error": "no file"}), 400

    file = request.files["file"]

    # 임시 파일 저장
    with tempfile.NamedTemporaryFile(delete=False, suffix=".wav") as tmp:
        file.save(tmp.name)
        path = tmp.name

    # STT 처리
    result = model.transcribe(path)

    # 임시파일 삭제
    os.remove(path)

    return jsonify({"text": result["text"]})


if __name__ == "__main__":
    import os
    port = int(os.environ.get("PORT", 5000))
    app.run(host="0.0.0.0", port=port)