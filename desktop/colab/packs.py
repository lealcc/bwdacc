"""Build a Colab install plan from the same pinned graphs shipped with Android."""
import hashlib
import json
from pathlib import Path


FIRST_IMAGE = "Primeira imagem · MOSS"
PACKS = {
    FIRST_IMAGE: ["moss_t2i_api"],
    "Imagem rápida · Kromoss 8 passos": ["kromoss_t2i_api"],
    "Imagem com texto ou caixas · Ideogram e TurboTime": ["ideogram4_t2i_api", "ideogram4_turbotime_api"],
    "Fotografia · Krea RAW, Turbo e 4 passos": ["krea2_raw_api", "krea2_turbo_api", "krea2_turbo_4step_api"],
    "Editar e ampliar fotos · Klein e UltraSharp": ["klein_edit_api", "image_upscale_api", "background"],
    "Criar, animar e estender vídeo · MiniMax e Turbo": ["minimax_h3_i2v_api", "minimax_h3_turbo_api", "extend"],
    "Editar clipes · MiniMax Ref2VA e Turbo": ["minimax_h3_video_edit_api", "minimax_h3_turbo_api"],
    "Ampliar vídeo · Open-H3 compacto": ["open_h3_upscale_compact_api"],
    "Ampliar vídeo · Open-H3 completo": ["open_h3_upscale_api"],
    "Fragmentos · composição, objetos e mapas": ["fragments"],
    "Escrever · histórias, roteiros e prompts": ["writing"],
    "Sincronizar fala · MuseTalk 1.5": ["lipsync"],
    "Editar com Snofs Klein · arquivo próprio": ["snofs_klein_edit_api"],
}


def gpu_profile(gib):
    # CUDA reports usable GiB (a T4 reports about 14.6).
    if gib >= 30:
        return "24plus"
    if gib >= 21:
        return "24"
    if gib >= 14:
        return "16"
    if gib >= 7:
        return "8"
    raise ValueError("Escolha uma GPU com pelo menos 8 GB no menu Ambiente de execução.")


def pack_plan(name, profile, catalog, media, extra):
    workflows = {w["id"]: w for w in catalog["workflows"]}
    operations = {Path(w["base_graph"]).stem: w for w in media["operations"]}
    models = {**catalog["models"], **media["models"], **extra["models"]}
    assets, graphs, packages, selectable = {}, {}, {"comfyui", "kjnodes", "rgthree"}, []
    def add(entry, path):
        graphs[path] = entry["sha256"]
        for dependency in entry["model_dependencies"]:
            assets[dependency] = models[dependency]
        packages.update(entry.get("package_dependencies", []))

    nodes = set()
    for key in PACKS[name]:
        if key in workflows:
            workflow = workflows[key]
            entry = workflow["profiles"][profile]
            if entry["status"] != "available":
                raise ValueError(workflow["name"] + " indisponível nesta GPU. " + entry.get("reason", ""))
            add(entry, entry["graph"])
            selectable.append(key)
        elif key in operations:
            op = operations[key]
            if op["profiles"][profile] != "available":
                raise ValueError(op["name"] + " exige uma GPU de 24 GB ou mais.")
            add(op, op["base_graph"])
            if key.startswith("open_h3"):
                packages.update(("momentos", "latent_upscaler"))
                if key == "open_h3_upscale_api":
                    packages.add("open_h3_regenerate")
        elif key == "background":
            dep = "background_removal/birefnet.safetensors"
            assets[dep] = models[dep]
            nodes.update(("LoadBackgroundRemovalModel", "RemoveBackground"))
        elif key == "fragments":
            for asset in extra["visual"]["files"]:
                assets[asset["destination"]] = asset
            packages.update(("momentos", "controlnet_aux", "efficientsam3", "iopath"))
            nodes.update(("BwdaccVisualExtract", "Canny", "DepthAnythingV2Preprocessor", "DWPreprocessor", "LineArtPreprocessor"))
        elif key == "writing":
            dep = "llm/qwen2.5-3b-instruct-q4_k_m.gguf"
            assets[dep] = models[dep]
            nodes.add("BwdaccStoryWriter")
        elif key == "lipsync":
            packages.add("momentos")
            for item in extra["musetalk"]["files"]:
                dest = "models/bwdacc_musetalk/" + item["path"]
                assets[dest] = dict(item, destination=dest)
            nodes.add("BwdaccMuseTalk")
        elif key == "extend":
            extension = catalog["addons"]["video_extension"]
            variants = [v for v in extension["variants"] if v["profile"] == profile]
            if not variants:
                raise ValueError("Extensão de vídeo indisponível neste perfil de memória.")
            for variant in variants:
                add(variant, variant["graph"])
            packages.update(extension["packages"])
        else:
            deps = (["diffusion_models/flux-2-klein-4b-fp8.safetensors", "text_encoders/qwen_3_4b.safetensors",
                     "vae/flux2-vae.safetensors"] if key == "klein_edit_api" else
                    ["diffusion_models/minimax_h3_ref2va_pruned_int8_convrot.safetensors",
                     "text_encoders/qwen3vl_32b_minimax_h3_nvfp4_awq.safetensors",
                     "vae/minimax_h3_video_vae_fp16.safetensors", "vae/minimax_h3_audio_vae_fp32.safetensors",
                     "vae/minimax_h3_video_vae_int8_convrot.safetensors"])
            if key == "minimax_h3_video_edit_api" and profile == "8":
                raise ValueError("Edição de clipes requer pelo menos o perfil de 16 GB.")
            add({"sha256": extra["graphs"][key], "model_dependencies": deps}, key + ".json")
    return {"name": name, "profile": profile, "models": assets, "graphs": graphs,
            "packages": sorted(packages), "nodes": sorted(nodes), "selectable": selectable}


def checked_graph(data, digest):
    # Published media manifests also contain hashes from a Windows checkout.
    canonical = data.replace(b"\r\n", b"\n")
    if not any(hashlib.sha256(value).hexdigest() == digest
               for value in (data, canonical, canonical.replace(b"\n", b"\r\n"))):
        raise ValueError("O workflow baixado difere do catálogo. Reabra o notebook oficial.")
    return json.loads(data)
