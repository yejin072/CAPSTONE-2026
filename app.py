import os
import tempfile
import subprocess
from flask import Flask, request, jsonify
from google.cloud import speech

app = Flask(__name__)
client = speech.SpeechClient()


@app.route("/", methods=["GET"])
def health():
    return "OK", 200


@app.route("/stt", methods=["POST"])
def stt():
    try:
        file = request.files["file"]

        # 1. m4a 임시 저장
        with tempfile.NamedTemporaryFile(suffix=".m4a", delete=False) as f:
            f.write(file.read())
            m4a_path = f.name

        wav_path = m4a_path.replace(".m4a", ".wav")

        # 2. ffmpeg 변환 (핵심)
        subprocess.run([
            "ffmpeg", "-y",
            "-i", m4a_path,
            "-ar", "16000",
            "-ac", "1",
            wav_path
        ], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

        # 3. wav 읽기
        with open(wav_path, "rb") as audio_file:
            content = audio_file.read()

        audio = speech.RecognitionAudio(content=content)

        config = speech.RecognitionConfig(
            encoding = speech.RecognitionConfig.AudioEncoding.LINEAR16,
            sample_rate_hertz=16000,
            language_code="ko-KR"
        )

        response = client.recognize(config=config, audio=audio)

        text = ""
        for result in response.results:
            text += result.alternatives[0].transcript

        # 4. 결과 반환
        return jsonify({"text": text})

    except Exception as e:
        return jsonify({"error": str(e)}), 500