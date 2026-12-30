FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    BIDMART_DATA=/data \
    BIDMART_DB=/data/bidmart.db \
    BIDMART_UPLOADS=/data/uploads \
    BIDMART_WEB=/srv/bidmart/web

WORKDIR /srv/bidmart

RUN groupadd --system bidmart \
    && useradd --system --gid bidmart --create-home --shell /usr/sbin/nologin bidmart

COPY app/requirements.txt /srv/bidmart/app/requirements.txt
RUN pip install --no-cache-dir -r /srv/bidmart/app/requirements.txt

COPY app /srv/bidmart/app
COPY web /srv/bidmart/web

RUN mkdir -p /data/uploads \
    && chown -R bidmart:bidmart /data /srv/bidmart

WORKDIR /srv/bidmart/app
USER bidmart

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/api/health', timeout=3)"

CMD ["gunicorn", "-w", "2", "-b", "0.0.0.0:8000", "app:app"]
