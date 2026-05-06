from flask import Flask, request, Response
import json
import tempfile
import subprocess
from google.cloud import speech

app = Flask(__name__)
client = speech.SpeechClient()


@app.route("/", methods=["GET"])
def health():
    return "STT server running", 200


@app.route("/stt", methods=["POST"])
def stt():
    try:
        if "file" not in request.files:
            return Response(
                json.dumps({"error": "no file"}, ensure_ascii=False),
                mimetype="application/json"
            )

        file = request.files["file"]

        with tempfile.NamedTemporaryFile(suffix=".m4a", delete=False) as f:
            f.write(file.read())
            m4a_path = f.name

        wav_path = m4a_path.replace(".m4a", ".wav")

        subprocess.run([
            "ffmpeg", "-y",
            "-i", m4a_path,
            "-ar", "16000",
            "-ac", "1",
            wav_path
        ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

        with open(wav_path, "rb") as audio_file:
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

        return Response(
            json.dumps({"text": text}, ensure_ascii=False),
            mimetype="application/json"
        )

    except Exception as e:
        return Response(
            json.dumps({"error": str(e)}, ensure_ascii=False),
            mimetype="application/json"
        )


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)