from flask import Flask, request, jsonify
import tempfile
import subprocess
import os
import requests

app = Flask(__name__)

OPENAI_API_KEY = os.getenv("OPENAI_API_KEY")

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
                "file": f,
                "model": (None, "gpt-4o-mini-transcribe")
            }
        )

    return response.json()


@app.route("/stt", methods=["POST"])
def stt():
    if "file" not in request.files:
        return jsonify({"error": "no file"}), 400

    file = request.files["file"]

    # 임시 저장
    with tempfile.TemporaryDirectory() as tmpdir:
        input_path = os.path.join(tmpdir, file.filename)
        wav_path = os.path.join(tmpdir, "audio.wav")

        file.save(input_path)

        try:
            # 1. wav 변환
            convert_to_wav(input_path, wav_path)

            # 2. STT 호출
            result = call_stt(wav_path)

            return jsonify(result)

        except subprocess.CalledProcessError:
            return jsonify({"error": "ffmpeg convert failed"}), 500
        except Exception as e:
            return jsonify({"error": str(e)}), 500


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=8080)