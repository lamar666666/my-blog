FROM python:3.12-slim
WORKDIR /app
# 离线 wheel（linux cp312），避免服务器构建时访问 PyPI 慢或被限流
COPY wheels /wheels
RUN pip install --no-cache-dir --no-index --find-links=/wheels edge-tts==7.4.2
COPY tts_server.py /app/tts_server.py
EXPOSE 8811
CMD ["python", "-u", "/app/tts_server.py"]
