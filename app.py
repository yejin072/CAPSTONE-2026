from flask import Flask, request, jsonify
from google.cloud import speech
import io

app = Flask(__name__)

# 서비스 계정 기반 자동 인증
client = speech.SpeechClient()

@app.route("/", methods=["GET"])
def health():
    return "STT server running", 200


@app.route("/stt", methods=["POST"])
def stt():
    try:
        if "file" not in request.files:
            return jsonify({"error": "no file"}), 400

        audio_file = request.files["file"]
        content = audio_file.read()

        audio = speech.RecognitionAudio(content=content)

        config = speech.RecognitionConfig(
            encoding=speech.RecognitionConfig.AudioEncoding.LINEAR16,
            sample_rate_hertz=16000,
            language_code="ko-KR"
        )

        response = client.recognize(config=config, audio=audio)

        text = ""
        for result in response.results:
            text += result.alternatives[0].transcript

        return jsonify({"text": text})

    except Exception as e:
        return jsonify({"error": str(e)}), 500


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)