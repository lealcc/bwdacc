"""Prepare optional tool runtimes inside the disposable Colab machine."""
import os
from pathlib import Path
import shutil
import subprocess
import sys


def prepare_tool_runtime(ids, studio, comfy, python, resources, cuda_arch):
    environment = os.environ.copy()
    if "writing" in ids:
        node = comfy / "custom_nodes/bwdacc_story"
        node.mkdir(exist_ok=True)
        for name, source in resources["writer"].items():
            (node / name).write_text(source, encoding="utf-8")
        source = studio / "llama.cpp"
        revision = resources["llama_revision"]
        if not (source / ".git").is_dir():
            subprocess.run(["git", "init", "-q", str(source)], check=True)
        subprocess.run(["git", "-C", str(source), "fetch", "-q", "--depth=1", "https://github.com/ggml-org/llama.cpp", revision], check=True)
        subprocess.run(["git", "-C", str(source), "checkout", "-q", "--detach", revision], check=True)
        build = source / "build"
        subprocess.run(["cmake", "-S", str(source), "-B", str(build), "-DGGML_CUDA=ON",
                        "-DGGML_NATIVE=OFF", "-DLLAMA_BUILD_TESTS=OFF", "-DLLAMA_BUILD_EXAMPLES=OFF",
                        "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_CUDA_ARCHITECTURES=" + cuda_arch], check=True)
        subprocess.run(["cmake", "--build", str(build), "--target", "llama-server", "-j", "2"], check=True)
        executable = build / "bin/llama-server"
        subprocess.run([str(executable), "--version"], check=True)
        environment.update(BWDACC_LLAMA_SERVER=str(executable), BWDACC_WRITING_DIR=str(comfy / "models/llm"))
    if "lipsync" in ids:
        root = comfy / "models/bwdacc_musetalk"
        child = root / "environment/bin/python"
        if not child.is_file():
            if shutil.which("uv"):
                subprocess.run(["uv", "venv", "--seed", "--system-site-packages", "--python", sys.executable, str(root / "environment")], check=True)
            else:
                subprocess.run([sys.executable, "-m", "venv", "--system-site-packages", str(root / "environment")], check=True)
        subprocess.run([str(child), "-m", "pip", "install", "--quiet", *resources["lipsync_dependencies"]], check=True)
        subprocess.run([str(child), "-I", "-c", "import torch, diffusers, transformers, mediapipe, librosa, cv2; assert torch.cuda.is_available()"], check=True)
        (root / "runner.py").write_text(resources["lipsync_runner"], encoding="utf-8")
        (root / "ready.json").write_text('{"version":1}', encoding="utf-8")
    if "fragments" in ids:
        subprocess.run([str(python), "-c", "from transformers import Florence2ForConditionalGeneration; import ftfy, portalocker, timm, pycocotools"], check=True)
    return environment
