(() => {
  const {session, nonce, helper, client} = BWDACC_CONFIG;
  const url = new URL(helper);
  url.hash = new URLSearchParams({session, nonce, client});
  const destination = url.origin;
  let peer;
  const send = (type, data = {}) => peer?.postMessage({type, nonce, session, ...data}, destination);
  let active = true;
  const onMessage = async event => {
    if (!active || event.origin !== destination || event.source !== peer ||
        event.data?.session !== session || event.data?.nonce !== nonce) return;
    const data = event.data;
    if (data.type !== "bwdacc-mailbox" && data.type !== "bwdacc-request") return;
    try {
      await google.colab.kernel.invokeFunction("bwdacc.inbox." + session,
        [nonce, data.type, data.type === "bwdacc-mailbox" ? data.file : data.envelope], {});
      if (data.type === "bwdacc-request") send("bwdacc-ack", {id:data.envelope.id});
    } catch { /* The reader retries the same envelope on a delayed or suspended tab. */ }
  };
  window.addEventListener("message", onMessage);
  window.addEventListener("pagehide", () => {
    active = false; send("bwdacc-stop"); window.removeEventListener("message", onMessage);
  }, {once:true});
  const frame = document.createElement("iframe");
  frame.title = "Arquivo privado da sessão";
  frame.style.cssText = "display:block;border:0;width:100%;height:100px";
  frame.referrerPolicy = "no-referrer";
  frame.src = url.href;
  frame.onload = () => { peer = frame.contentWindow; send("bwdacc-init"); };
  document.body.append(frame);
})();
