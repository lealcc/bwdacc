"""Bootstrap the notebook's own ComfyUI and display its pairing controls."""
import subprocess
import sys
import tempfile
import urllib.parse
import urllib.request


def boot(pack_name):
    import torch
    try:
        import qrcode
    except ImportError:
        subprocess.run([sys.executable, "-m", "pip", "install", "-q", "qrcode==8.2"], check=True)
    import ipywidgets as widgets
    from IPython.display import display

    if not torch.cuda.is_available():
        raise RuntimeError("Selecione Ambiente de execução > Alterar tipo > GPU e rode a célula novamente.")
    props = torch.cuda.get_device_properties(0)
    profile_id = gpu_profile(props.total_memory / 1024**3)
    content = Path("/content")
    studio = content / "bwdacc-colab-studio"
    studio.mkdir(exist_ok=True)
    base = "https://raw.githubusercontent.com/lealcc/bwdacc/243b05abc850f3fe74579501de23361a1e8c699d/"
    with urllib.request.urlopen(base + "app/src/main/assets/workflows/catalog.json", timeout=30) as r:
        catalog = json.load(r)
    comfy = studio / "ComfyUI"
    with urllib.request.urlopen(base + "app/src/main/assets/workflows/media-operations.json", timeout=30) as r:
        media = json.load(r)
    plan = pack_plan(pack_name, profile_id, catalog, media, PACK_RESOURCES)
    workflow_root = base + "app/src/main/assets/workflows/"
    graphs = {}
    for path, digest in plan["graphs"].items():
        with urllib.request.urlopen(workflow_root + path, timeout=30) as r:
            graphs[path] = checked_graph(r.read(), digest)
    print(f"{pack_name} · {props.name} · perfil {profile_id} GB", flush=True)
    assets = list(plan["models"].values())
    print(f"{len(graphs)} workflows · {sum(a['bytes'] for a in assets)/1e9:.1f} GB de modelos no total.", flush=True)
    def valid(path, asset):
        if not path.is_file() or path.stat().st_size != asset["bytes"]:
            return False
        with path.open("rb") as f:
            return hashlib.file_digest(f, "sha256").hexdigest() == asset["sha256"]
    pending = [a for a in assets if not valid(comfy / a["destination"], a)]
    for asset in pending:
        if not asset.get("url") and not valid(content / Path(asset["destination"]).name, asset):
            raise RuntimeError("Este arquivo exige sua cópia autorizada. Em Arquivos do Colab, envie para /content: "
                               + Path(asset["destination"]).name + ". Depois rode a mesma célula.")
    space = sum(a["bytes"] for a in pending if a.get("url"))
    if shutil.disk_usage(studio).free < space + 1024**3:
        raise RuntimeError(f"Este pacote precisa de mais {space/1e9:.1f} GB para os modelos. Escolha um pacote menor ou um disco maior.")
    packages = dict(catalog["packages"])
    for name in ("latent_upscaler", "open_h3_regenerate"):
        spec = media["packages"][name]
        packages[name] = dict(repository=spec["repository"],
                              revision=spec.get("revision") or PACK_RESOURCES["latent_upscaler_revision"],
                              destination="custom_nodes/" + name)
    packages["controlnet_aux"] = dict(repository="https://github.com/Fannovel16/comfyui_controlnet_aux",
                                      revision=PACK_RESOURCES["controlnet_aux_revision"],
                                      destination="custom_nodes/comfyui_controlnet_aux")
    for vendor in PACK_RESOURCES["vendors"]:
        upstream = vendor["url"].split("/zip/")[0].replace("codeload.github.com", "github.com")
        packages[vendor["id"]] = dict(repository=upstream, revision=vendor["revision"], destination=vendor["destination"])
    # Install core before packages whose destination is inside the Comfy checkout.
    for name in sorted(plan["packages"], key=lambda n: (0 if n == "comfyui" else 1 if n == "momentos" else 2, n)):
        if name == "momentos":
            dest = comfy / "custom_nodes/momentos_workflows"
            if not dest.exists():
                with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
                    checkout = Path(tmp) / "source"
                    subprocess.run(["git", "clone", "-q", "--filter=blob:none", "--no-checkout",
                                    "https://github.com/lealcc/bwdacc.git", str(checkout)], check=True)
                    subprocess.run(["git", "-C", str(checkout), "checkout", base.rstrip("/").split("/")[-1],
                                    "--", "server/momentos_workflows"], check=True)
                    (checkout / "server/momentos_workflows").rename(dest)
            continue
        pkg = packages[name]
        dest = comfy / pkg["destination"]
        if not dest.exists():
            dest.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.TemporaryDirectory(dir=dest.parent) as temp:
                checkout = Path(temp) / "checkout"
                subprocess.run(["git", "init", "-q", str(checkout)], check=True)
                subprocess.run(["git", "-C", str(checkout), "fetch", "-q", "--depth=1", pkg["repository"], pkg["revision"]], check=True)
                subprocess.run(["git", "-C", str(checkout), "checkout", "-q", "--detach", "FETCH_HEAD"], check=True)
                checkout.rename(dest)
        rev = subprocess.check_output(["git", "-C", str(dest), "rev-parse", "HEAD"], text=True).strip()
        if rev != pkg["revision"]:
            raise RuntimeError(f"A revisão instalada de {name} difere do catálogo.")
    python = studio / "venv/bin/python"
    if not python.exists() or subprocess.run([str(python), "-m", "pip", "--version"], stdout=subprocess.DEVNULL).returncode:
        if shutil.which("uv"):
            subprocess.run(["uv", "venv", "--python", sys.executable, "--seed", "--system-site-packages",
                            "--allow-existing", str(python.parents[1])], check=True)
        else:
            subprocess.run([sys.executable, "-m", "venv", "--system-site-packages", str(python.parents[1])], check=True)
    # Keep the Colab kernel and its preinstalled CUDA build intact.
    requirements = [comfy / packages[name]["destination"] / "requirements.txt" for name in plan["packages"] if name not in ("momentos", "efficientsam3", "iopath")]
    args = [str(python), "-m", "pip", "install", "--disable-pip-version-check", "--quiet"]
    for req in requirements:
        if req.exists():
            args.extend(["-r", str(req)])
    if "fragments" in PACKS[pack_name]:
        args.extend(["transformers==5.22.1", "timm==1.0.22", "ftfy==6.1.1", "portalocker==3.2.0", "pycocotools==2.0.10"])
    subprocess.run(args, check=True)
    for index, asset in enumerate(pending, 1):
        dest = comfy / asset["destination"]
        dest.parent.mkdir(parents=True, exist_ok=True)
        print(f"Arquivo {index}/{len(pending)} · {dest.name} ({asset['bytes']/1e9:.1f} GB)", flush=True)
        if not asset.get("url"):
            import os
            link = dest.with_suffix(".verified")
            link.unlink(missing_ok=True)
            os.link(content / dest.name, link)
            link.replace(dest)
            continue
        temp = dest.with_suffix(".part")
        subprocess.run(["curl", "--fail", "--location", "--retry", "3", "--continue-at", "-", "--silent", "--show-error",
                        "--output", str(temp), asset["url"]], check=True)
        if not valid(temp, asset):
            temp.unlink(missing_ok=True)
            raise RuntimeError("Download incompleto. Rode a célula novamente.")
        temp.replace(dest)
    graph_dir = studio / "workflows" / profile_id
    graph_dir.mkdir(parents=True, exist_ok=True)
    for path, graph in graphs.items():
        (graph_dir / Path(path).name).write_text(json.dumps(graph), encoding="utf-8")
    cuda_arch = str(props.major) + str(props.minor)
    env = prepare_tool_runtime(PACKS[pack_name], studio, comfy, python, PACK_RESOURCES, cuda_arch)
    import socket
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    log = (studio / "comfy.log").open("wb")
    proc = subprocess.Popen([str(python), "main.py", "--listen", "127.0.0.1", "--port", str(port),
                             "--disable-auto-launch"], cwd=comfy, stdout=log, stderr=log, env=env)
    log.close()
    try:
        for _ in range(150):
            if proc.poll() is not None:
                raise RuntimeError("ComfyUI encerrou. Consulte /content/bwdacc-colab-studio/comfy.log.")
            try:
                with urllib.request.urlopen(f"http://127.0.0.1:{port}/system_stats", timeout=2) as res:
                    if res.status == 200:
                        break
            except OSError:
                pass
            time.sleep(1)
        else:
            raise RuntimeError("ComfyUI não iniciou no tempo esperado.")
        required_nodes = {node["class_type"] for graph in graphs.values() for node in graph.values()}
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/object_info", timeout=30) as r:
            inventory = json.load(r)
        missing = sorted((required_nodes | set(plan["nodes"])) - inventory.keys())
        if missing:
            raise RuntimeError("ComfyUI não carregou estes nodes: " + ", ".join(missing))
        print("Modelos, LoRAs e workflows conferidos.", flush=True)
        status = widgets.Label(value="Copie o convite e cole em Ajustes › Conexão no bwdacc.")
        invitation = widgets.Textarea(layout=widgets.Layout(width="100%"), description="Convite")
        renew = widgets.Button(description="Novo convite", disabled=True)
        finish = widgets.Button(description="Liberar GPU")
        def approve(name):
            status.value = f"Celular conectado: {name}"
            return True
        template = next((g for path, g in graphs.items() if Path(path).name.startswith("moss_t2i_api_")), None)
        prompt_box = widgets.Textarea(placeholder="Descreva a imagem para o teste MOSS")
        generate = widgets.Button(description="Gerar imagem")
        download = widgets.Button(description="Baixar imagem", disabled=True)
        result_path = studio / "bwdacc-primeira-imagem.png"
        def download_image(_):
            from google.colab import files
            files.download(str(result_path))
        download.on_click(download_image)
        output = widgets.Output()
        def run_smoke(_):
            prompt = prompt_box.value.strip()
            if not prompt or generate.disabled:
                return
            generate.disabled = True
            def generate_one():
                try:
                    graph = json.loads(json.dumps(template))
                    graph["4"]["inputs"]["text"] = prompt
                    graph["6"]["inputs"].update(width=512, height=512)
                    graph["10"]["inputs"].update(seed=secrets.randbits(52), steps=6)
                    origin = f"http://127.0.0.1:{port}"
                    request = urllib.request.Request(origin + "/prompt", json.dumps({"prompt": graph}).encode(),
                                                     {"Content-Type": "application/json"})
                    with urllib.request.urlopen(request, timeout=25) as res:
                        job = json.load(res)["prompt_id"]
                    for attempt in range(180):
                        if proc.poll() is not None:
                            raise RuntimeError("ComfyUI encerrou.")
                        time.sleep(2)
                        with urllib.request.urlopen(origin + "/history/" + job, timeout=10) as res:
                            history = json.load(res).get(job)
                        if not history:
                            continue
                        if history.get("status", {}).get("status_str") == "error":
                            raise RuntimeError("ComfyUI registrou erro de execução.")
                        img = history["outputs"]["12"]["images"][0]
                        query = urllib.parse.urlencode({k: img[k] for k in ("filename","subfolder","type")})
                        with urllib.request.urlopen(origin + "/view?" + query, timeout=15) as res:
                            preview = res.read()
                        result_path.write_bytes(preview)
                        download.disabled = False
                        output.clear_output(wait=True)
                        with output:
                            display(widgets.Image(value=preview, format="png"))
                        return
                    raise RuntimeError("Tempo de espera excedido. Confira a fila antes de repetir.")
                except Exception as exc:
                    output.append_stderr("Falha no teste MOSS: " + str(exc) + "\n")
                finally:
                    generate.disabled = proc.poll() is not None
            threading.Thread(target=generate_one, daemon=True).start()
        generate.on_click(run_smoke)
        if template is not None:
            display(widgets.VBox([widgets.Label(value="Teste no próprio notebook"), prompt_box, widgets.HBox([generate, download]), output]))
        session = Session(content, port, approve)
        session.pack_name = pack_name
        session.profile = profile_id
        session.installed = list(PACKS[pack_name])
        from google.colab import output as colab_output
        from IPython.display import Javascript
        nonce = secrets.token_hex(16)
        copy_invite = widgets.Output()
        qr_image = widgets.Image(format="png", layout=widgets.Layout(width="170px"))
        def new_invite(_=None):
            invitation.value = session.renew()
            import io, qrcode
            stream = io.BytesIO()
            qrcode.make(invitation.value).save(stream, format="PNG")
            qr_image.value = stream.getvalue()
            copy_invite.clear_output(wait=True)
            with copy_invite:
                display(Javascript("""
                    const invite = INVITATION;
                    const button = document.createElement('button');
                    button.textContent = 'Copiar convite';
                    button.style.cssText='padding:.6em 1.2em;border:0;border-radius:2em;background:#6950af;color:white;cursor:pointer';
                    button.onclick = async () => {
                      try { await navigator.clipboard.writeText(invite); button.textContent='Copiado'; }
                      catch { button.textContent='Selecione e copie o campo Convite abaixo'; }
                    };
                    document.body.append(button);
                """.replace("INVITATION", json.dumps(invitation.value), 1)))
            status.value = "No app, leia o QR ou cole o convite. Ele vale por 10 minutos."
        def ready():
            renew.disabled = False
            new_invite()
        inbox = DriveInbox(session, nonce, ready)
        session.inbox = inbox
        session.start()
        colab_output.register_callback("bwdacc.inbox." + session.id, inbox.message)
        def end(_):
            if _ is None and proc.poll() is None:
                with urllib.request.urlopen(f"http://127.0.0.1:{port}/queue", timeout=5) as r:
                    queue_state = json.load(r)
                if queue_state.get("queue_running") or queue_state.get("queue_pending"):
                    raise RuntimeError("Ainda há gerações na fila. Aguarde o resultado antes de trocar de pacote.")
            session.close()
            if proc.poll() is None:
                proc.terminate()
            invitation.value = ""
            qr_image.value = b""
            copy_invite.clear_output()
            finish.disabled = renew.disabled = generate.disabled = True
            status.value = "Conector encerrado. Desconecte o ambiente no Colab para liberar a GPU."
        renew.on_click(new_invite)
        def release(_):
            try:
                end(finish)
            finally:
                from google.colab import runtime
                runtime.unassign()
        finish.on_click(release)
        status.value = "Autorize o arquivo privado do bwdacc abaixo."
        options = {"session":session.id, "nonce":nonce, "helper":DRIVE_HELPER, "client":WEB_CLIENT}
        display(widgets.HBox([finish, widgets.Label(value=f"{props.name} · {pack_name}")]))
        if template is not None and not WEB_CLIENT:
            print("O teste acima já funciona. Para parear, use o kit pessoal ou uma conta da prévia.")
        display(widgets.VBox([status, qr_image, copy_invite, invitation, renew]))
        display(Javascript(DRIVE_BRIDGE.replace("BWDACC_CONFIG", json.dumps(options), 1)))
        return end
    except BaseException:
        if proc.poll() is None:
            proc.terminate()
        raise
