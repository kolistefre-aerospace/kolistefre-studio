# Kolistefre AI — Self-Hosted Model Server (Ollama & vLLM)

Run your own **zero-API-fee** coding model server and connect it directly to both the **Kolistefre AI Android app** and the **GitHub Pages Studio**.

> **Note:** `qwen2.5-coder:7b` is an open-source base model until you swap in your own merged fine-tuned weights (GGUF for Ollama or Hugging Face directory for vLLM).

---

## Option A: Ollama (Easiest — PC, Mac, Linux VPS, or GPU server)

1. Start Ollama with CORS already enabled for GitHub Pages:
   ```bash
   cd server
   docker compose -f docker-compose.ollama.yml up -d
   ```
2. Pull the base coding model and build your custom `kolistefre-coder` model:
   ```bash
   docker exec -it kolistefre-ollama ollama pull qwen2.5-coder:7b
   docker exec -it kolistefre-ollama ollama create kolistefre-coder -f /Modelfile.kolistefre
   ```
   *(To use your own fine-tuned `.gguf` model later, mount it into the container and update `FROM` in `Modelfile.kolistefre`.)*

3. Expose securely over HTTPS (required by GitHub Pages):
   ```bash
   cloudflared tunnel --url http://localhost:11434
   ```
   Copy the `https://xxxx.trycloudflare.com` URL printed in the terminal.

4. Connect inside **Kolistefre AI Studio** → **Connect Model**:
   - **Provider Type:** `Ollama`
   - **Base URL:** `https://xxxx.trycloudflare.com` (no trailing slash)
   - **Model ID:** `kolistefre-coder`
   - **API Key:** leave blank (or add a reverse-proxy auth layer before making a permanent public URL!)

---

## Option B: vLLM (High-Speed CUDA GPU Production Server)

Requires an **NVIDIA GPU** (e.g. RunPod, Lambda Labs, Vast.ai, or GPU Linux server) with Docker + NVIDIA Container Toolkit.

1. Set your own secret API key and model path (never commit `.env` or keys to GitHub):
   ```bash
   export VLLM_API_KEY="replace-with-a-strong-random-key"
   export MODEL_ID="Qwen/Qwen2.5-Coder-7B-Instruct"   # or path to your merged LoRA model
   cd server
   docker compose -f docker-compose.vllm.yml up -d
   ```
2. Expose over HTTPS (Cloudflare Tunnel or Caddy with your own domain):
   ```bash
   cloudflared tunnel --url http://localhost:8000
   ```
3. Connect inside **Kolistefre AI Studio** → **Connect Model**:
   - **Provider Type:** `OpenAI-Compatible`
   - **Base URL:** `https://xxxx.trycloudflare.com/v1`
   - **Model ID:** `kolistefre-coder`
   - **API Key:** the exact `VLLM_API_KEY` you set above
