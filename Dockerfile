FROM python:3.10-slim

WORKDIR /app

# ffmpeg 설치 (Whisper 필수)
RUN apt-get update && apt-get install -y ffmpeg

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY . .

ENV PORT 8080

CMD ["python", "app.py"]