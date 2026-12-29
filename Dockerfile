# Root Dockerfile for JOURNEX Flask REST API.
# Allows Render (and standard `docker build .`) to build even when Root Directory is left blank.
# Mirrors backend/Dockerfile cleanly using root .dockerignore to exclude non-backend files.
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

COPY backend/requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY backend/ .

# Defensive cleanup in case local artifacts were present in build context
RUN rm -rf .venv venv env .pytest_cache instance tests .env \
    && mkdir -p /app/instance

# Ensure the ML risk model artifact exists (it is gitignored via *.joblib)
RUN if [ ! -f app/ml/models/risk_model.joblib ]; then \
      python -m app.ml.train; \
    fi

# Run as unprivileged user with writable instance directory (for optional internal SQLite)
RUN useradd --create-home --shell /bin/sh journex && chown -R journex:journex /app
USER journex

EXPOSE 5000

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD curl -fsS "http://127.0.0.1:${PORT}/api/v1/health" || exit 1

CMD ["python", "scripts/init_render_db.py", "--serve"]
