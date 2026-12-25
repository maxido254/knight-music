FROM python:3.13-slim
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg && rm -rf /var/lib/apt/lists/*
# YouTube needs Deno
COPY --from=denoland/deno:bin /deno /usr/local/bin/deno
RUN pip install --no-cache-dir -U "yt-dlp[default]" mutagen
COPY server.py /app/server.py
USER nobody
ENV HOME=/tmp
CMD ["python", "/app/server.py"]
