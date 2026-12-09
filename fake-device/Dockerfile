FROM python:3.13-slim

# 로그를 모아 두지 않고 바로 출력.
ENV PYTHONUNBUFFERED=1

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY main.py .

RUN useradd --system --no-create-home app && mkdir /state && chown app /state
USER app

CMD ["python", "main.py"]