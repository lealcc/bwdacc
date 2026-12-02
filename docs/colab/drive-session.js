"use strict";
(() => {
  const params = new URLSearchParams(location.hash.slice(1));
  const clientId = params.get("client") || "620221445997-hpj6gce0p47acaql4en15eumih1foet7.apps.googleusercontent.com";
  const session = params.get("session") || "";
  const nonce = params.get("nonce") || "";
  const scope = "https://www.googleapis.com/auth/drive.file";
  const button = document.querySelector("#connect");
  const status = document.querySelector("#status");
  let origin, bearer, file, version, timer, busy = false;
  const notebook = parent !== window ? parent : null;
  if (!notebook || !/^[0-9]+-[\w-]+\.apps\.googleusercontent\.com$/.test(clientId) ||
      !/^[0-9a-f]{32}$/.test(session) || !/^[0-9a-f]{32}$/.test(nonce)) {
    status.textContent = "Abra o notebook do bwdacc para começar.";
    return;
  }
  const send = (type, data = {}) => notebook.postMessage({type, nonce, session, ...data}, origin);
  function stop(message) {
    clearTimeout(timer);
    bearer = null;
    status.textContent = message;
    button.hidden = false;
    button.disabled = false;
  }
  async function drive(url, options = {}) {
    const r = await fetch(url, {...options, credentials: "omit", redirect: "error", cache: "no-store",
      headers: {...options.headers, Authorization: "Bearer " + bearer}});
    if (!r.ok) throw Object.assign(new Error("Drive HTTP " + r.status), {status:r.status});
    return r;
  }
  async function create() {
    const boundary = "bwdacc" + crypto.randomUUID().replaceAll("-", "");
    const metadata = {name:"bwdacc-" + session.slice(0,8) + ".json", mimeType:"application/json",
      appProperties:{bwdaccSession:session}};
    const body = ["--" + boundary, "Content-Type: application/json", "", JSON.stringify(metadata),
      "--" + boundary, "Content-Type: application/json", "", JSON.stringify({bwdacc:2, session}),
      "--" + boundary + "--", ""].join("\r\n");
    const response = await drive("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id",
      {method:"POST", headers:{"Content-Type":"multipart/related; boundary=" + boundary}, body});
    const id = (await response.json()).id;
    if (!/^[\w-]{10,160}$/.test(id)) throw new Error("Arquivo inválido");
    return id;
  }
  async function poll() {
    if (!bearer || busy) return;
    busy = true;
    const target = "https://www.googleapis.com/drive/v3/files/" + file;
    let delay = 2000;
    try {
      const meta = await (await drive(target + "?fields=version,trashed,size")).json();
      if (meta.trashed) { stop("Arquivo na lixeira. Rode a célula para uma nova sessão."); return; }
      if (Number(meta.size) > 3 * 1024 * 1024) throw new Error("Arquivo excede o limite.");
      if (meta.version !== version) {
        const value = await (await drive(target + "?alt=media")).json();
        if (value.session === session && value.bwdacc === 2 && typeof value.payload === "string" &&
            /^[a-f0-9]{32}$/.test(value.id)) {
          send("bwdacc-request", {envelope:{session, bwdacc:2, id:value.id, pair:value.pair === true, payload:value.payload}});
          // Retry delivery until the notebook acknowledges this specific envelope.
          if (awaiting !== value.id) { awaiting = value.id; acknowledged = false; }
          if (acknowledged) version = meta.version;
        } else version = meta.version;
      }
      status.textContent = "Arquivo privado conectado.";
    } catch (error) {
      if ([401,403,404].includes(error.status)) { stop("Reconecte a mesma conta Google para continuar."); return; }
      status.textContent = "Aguardando o Drive. Tentando novamente…";
      delay = 5000;
    } finally {
      busy = false;
      if (bearer) timer = setTimeout(poll, delay);
    }
  }
  let awaiting = "", acknowledged = false;
  window.addEventListener("message", event => {
    if (event.source !== notebook || event.data?.nonce !== nonce || event.data?.session !== session) return;
    let sender;
    try { sender = new URL(event.origin); } catch { return; }
    if (sender.protocol !== "https:" || !(sender.hostname.endsWith(".googleusercontent.com") ||
        sender.hostname === "colab.research.google.com" || sender.hostname.endsWith(".colab.google"))) return;
    if (origin && event.origin !== origin) return;
    if (event.data.type === "bwdacc-init") {
      origin = event.origin;
      button.disabled = !window.google?.accounts?.oauth2;
      status.textContent = button.disabled ? "O login Google não carregou." :
        "Arquivo da sessão · projeto Google " + clientId.split("-")[0];
      if (file && bearer) send("bwdacc-mailbox", {file});
    } else if (origin && event.data.type === "bwdacc-ack" && event.data.id === awaiting) acknowledged = true;
    else if (origin && event.data.type === "bwdacc-stop") {
      stop("Sessão encerrada."); button.disabled = true;
    }
  });
  button.onclick = () => {
    button.disabled = true;
    const client = google.accounts.oauth2.initTokenClient({client_id:clientId, scope,
      include_granted_scopes:false, error_callback:() => stop("Autorização interrompida. Tente novamente."),
      callback:async auth => {
        if (!auth.access_token || !google.accounts.oauth2.hasGrantedAllScopes(auth, scope)) {
          stop("O Google não autorizou o arquivo do bwdacc."); return;
        }
        try {
          bearer = auth.access_token;
          if (!file) file = await create();
          send("bwdacc-mailbox", {file});
          button.hidden = true;
          await poll();
        } catch { stop("Não foi possível abrir o arquivo privado. Confira a conta e tente novamente."); }
      }});
    client.requestAccessToken({prompt:""});
  };
})();
