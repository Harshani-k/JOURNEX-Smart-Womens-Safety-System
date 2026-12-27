# Production Dockerfile for JOURNEX Flask REST API
FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    FLASK_ENV=production \
    FLASK_APP=wsgi:application \
    PORT=5000

WORKDIR /app

# Install runtime deps needed by psycopg2/bcrypt
RUN apt-get update && apt-get install -y --no-install-recommends \
    libpq5 \
    curl \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY . .

# Ensure the ML risk model artifact exists (it is gitignored via *.joblib)
RUN if [ ! -f app/ml/models/risk_model.joblib ]; then \
      python -m app.ml.train; \
    fi

# Run as unprivileged user
RUN useradd --create-home --shell /bin/sh journex && chown -R journex:journex /app
USER journex

EXPOSE 5000

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD curl -fsS "http://127.0.0.1:${PORT}/api/v1/health" || exit 1

CMD ["sh", "-c", "flask db upgrade && exec gunicorn --bind 0.0.0.0:${PORT:-5000} --workers ${GUNICORN_WORKERS:-2} --threads ${GUNICORN_THREADS:-4} --timeout ${GUNICORN_TIMEOUT:-60} --access-logfile - --error-logfile - wsgi:application"]
