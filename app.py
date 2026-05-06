from flask import Flask, request, jsonify
from openai import OpenAI
import tempfile
import os

app = Flask(__name__)

client = OpenAI(api_key=os.environ.get("OPENAI_API_KEY"))

@app.route("/stt", methods=["POST"])
def stt():
    if "file" not in request.files:
        return jsonify({"error": "no file"}), 400

    file = request.files["file"]

    # 임시 파일 저장
    with tempfile.NamedTemporaryFile(delete=False, suffix=".m4a") as tmp:
        file.save(tmp.name)
        path = tmp.name

    # OpenAI Whisper API 호출
    with open(path, "rb") as audio_file:
        result = client.audio.transcriptions.create(
            model="whisper-1",
            file=audio_file
        )

    os.remove(path)

    return jsonify({"text": result.text})


if __name__ == "__main__":
    port = int(os.environ.get("PORT", 8080))
    app.run(host="0.0.0.0", port=port)