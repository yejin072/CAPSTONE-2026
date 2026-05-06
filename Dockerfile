FROM python:3.10-slim

WORKDIR /app

# 시스템 패키지 (필요 최소)
RUN apt-get update && apt-get install -y \
    curl \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY . .

ENV PORT 8080

CMD ["gunicorn", "-b", "0.0.0.0:8080", "app:app"]