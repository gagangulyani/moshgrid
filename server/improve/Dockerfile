FROM python:3.13-alpine
WORKDIR /app
COPY improve.py .
RUN mkdir /data && chown nobody /data
USER nobody
ENV IMPROVE_DB=/data/improve.db PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=60s CMD wget -qO- http://127.0.0.1:8080/health || exit 1
CMD ["python3", "-u", "improve.py"]
