#!/bin/bash

echo "Starting Ollama..."
ollama serve &

echo "Waiting for Ollama service to be ready..."

# 等待Ollama服务就绪（最多等待60秒）
MAX_WAIT=60
WAIT_INTERVAL=2
ELAPSED=0

while [ $ELAPSED -lt $MAX_WAIT ]; do
    if curl -s http://localhost:11434/api/tags > /dev/null 2>&1; then
        echo "Ollama service is ready!"
        break
    fi
    echo "Waiting for Ollama... ($ELAPSED/$MAX_WAIT seconds)"
    sleep $WAIT_INTERVAL
    ELAPSED=$((ELAPSED + WAIT_INTERVAL))
done

if [ $ELAPSED -ge $MAX_WAIT ]; then
    echo "ERROR: Ollama service did not become ready within $MAX_WAIT seconds"
    exit 1
fi

MODEL_NAME="nomic-embed-text"

echo "Checking if model $MODEL_NAME exists..."
if ollama list | grep -q "$MODEL_NAME"; then
    echo "Model $MODEL_NAME already exists, skipping pull."
else
    echo "Model $MODEL_NAME not found, pulling..."
    ollama pull "$MODEL_NAME"
    echo "Model $MODEL_NAME pulled successfully."
fi

echo "Ollama service is ready with model $MODEL_NAME."

wait