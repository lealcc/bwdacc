"""Bundle the connector into a portable, single-cell notebook."""
import json
import argparse
import re
from pathlib import Path

root = Path(__file__).resolve().parent
intro = """# bwdacc no seu celular

1. Para começar, deixe **Primeira imagem · MOSS** e toque em **▶**. Se o Colab pedir, selecione **T4 GPU**. O primeiro preparo baixa cerca de 15,5 GB na máquina do Google.
2. **Teste no notebook:** escreva uma ideia, toque em **Gerar imagem** e depois em **Baixar imagem**. No Android, abra o Vault do bwdacc, toque em **Importar imagens** e escolha a foto em Downloads.
3. **Gerar pelo app:** [crie seu kit pessoal uma vez](https://github.com/lealcc/bwdacc/blob/main/docs/COLAB-CONTA-PROPRIA.md) ou use uma conta cadastrada na prévia. Com saldo positivo de unidades do Colab, autorize o arquivo privado do bwdacc no notebook. No Android, vá a **Ajustes › Conexão › PC ou Google Colab** e leia o QR ou cole o convite. Escolha a mesma conta Google. Deixe a aba aberta. Envie um prompt pelo app e abra o resultado no **Vault**.
4. Para outra função, escolha um pacote abaixo e rode a célula de novo depois de salvar os resultados. Leia o novo QR no app. Os arquivos já baixados na mesma máquina são reaproveitados. Ao terminar, toque em **Liberar GPU**. Em **Ambiente de execução › Gerenciar sessões**, confira que a sessão encerrou.

[Instalar o app e ver os pacotes](https://github.com/lealcc/bwdacc/blob/main/docs/COLAB.md) · [Limites do Colab](https://research.google.com/colaboratory/faq.html#limitations-and-restrictions)
"""
parser = argparse.ArgumentParser()
parser.add_argument("--web-client", default="", help="Public Web OAuth client ID for a personal kit")
parser.add_argument("--local", action="store_true", help="Use the local OAuth origin on port 8716")
parser.add_argument("--output", type=Path, default=root / "bwdacc.ipynb")
args = parser.parse_args()
if args.web_client:
    if not re.fullmatch(r"[0-9]+-[a-zA-Z0-9_-]+\.apps\.googleusercontent\.com", args.web_client):
        parser.error("Use o ID público do cliente Web do Google.")
    if args.output.resolve() == (root / "bwdacc.ipynb").resolve():
        parser.error("Use --output para salvar o notebook pessoal em outro arquivo.")
    intro = intro.replace("bwdacc no seu celular", "Meu bwdacc · projeto " + args.web_client.split("-")[0])
    intro = re.sub(r"\[crie seu kit pessoal.*?prévia\.", "use o APK bwdacc pessoal deste kit.", intro)
helper = ("http://localhost:8716/drive-session.html" if args.local
          else "https://lealcc.github.io/bwdacc/colab/drive-session.html")
bridge = (root / "drive-bridge.js").read_text(encoding="utf-8")
from packs import FIRST_IMAGE, PACKS
form = ("#@title Preparar meu estúdio\nPACOTE = " + json.dumps(FIRST_IMAGE, ensure_ascii=False)
        + " #@param " + json.dumps(list(PACKS), ensure_ascii=False) + "\n")
repo = root.parents[1]
resources = json.loads((root / "pack-resources.json").read_text(encoding="utf-8"))
def load_json(path):
    return json.loads((repo / path).read_text(encoding="utf-8"))
def load_source(path):
    return (repo / path).read_text(encoding="utf-8")
resources["visual"] = load_json("desktop/Bwdacc.Desktop/Payload/visual-models.json")
runtime = load_json("desktop/Bwdacc.Desktop/Payload/runtime.json")
resources["vendors"] = [v for v in runtime["packages"] if v["id"] in ("efficientsam3", "iopath")]
resources["musetalk"] = load_json("server/musetalk/manifest.json")
resources["lipsync_dependencies"] = [v for v in load_source("server/musetalk/requirements.in").splitlines()
                                    if v and not v.startswith(("#", "torch"))]
resources["lipsync_runner"] = load_source("server/musetalk/runner.py")
resources["writer"] = {name: load_source("server/bwdacc_story/" + name) for name in ("__init__.py", "core.py")}
code = form + "WEB_CLIENT = " + repr(args.web_client) + "\nPACK_RESOURCES = " + repr(resources) + "\n" + "DRIVE_HELPER = " + repr(helper) + "\nDRIVE_BRIDGE = " + repr(bridge) + "\n\n"
code += "\n\n".join((root / name).read_text(encoding="utf-8") for name in ("packs.py","tools_runtime.py","session.py","drive_inbox.py","launch.py"))
code += '\n\nif callable(globals().get("_close_bwdacc")):\n    _close_bwdacc(None)\n_close_bwdacc = boot(PACOTE)\n'
notebook = {
    "nbformat": 4, "nbformat_minor": 5,
    "metadata": {"kernelspec": {"display_name": "Python 3", "name": "python3"},
                 "colab": {"name": args.output.name, "private_outputs": True},
                 "accelerator": "GPU"},
    "cells": [
        {"cell_type":"markdown","id":"instructions","metadata":{"id":"instructions"},"source":intro.splitlines(True)},
        {"cell_type":"code","id":"connect","metadata":{"id":"connect","cellView":"form"},"execution_count":None,"outputs":[],"source":code.splitlines(True)}
    ]
}
args.output.write_text(json.dumps(notebook,ensure_ascii=False,indent=1)+"\n",encoding="utf-8")
