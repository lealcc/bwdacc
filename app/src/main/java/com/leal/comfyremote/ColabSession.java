package com.leal.comfyremote;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** A notebook opened by the user. Only Google supplies the runtime address. */
final class ColabSession {
    static final String PREFIX = "bwdacc://colab?";
    static final String SCOPE = "oauth2:https://www.googleapis.com/auth/colaboratory.readonly";
    private static final String API = "https://colaboratory.googleapis.com/v1beta/runtimes";
    final String session, account, runtime, token;
    final String profile, packName;
    final List<String> installed = new ArrayList<>();
    final Uri document;
    final String mailbox;
    private static final String DRIVE_SCOPE = "oauth2:https://www.googleapis.com/auth/drive.file";
    private static final Object INBOX_LOCK = new Object();
    private final Context app;
    private String url, runtimeToken;
    private long refreshAt;

    ColabSession(Context context, JSONObject record) throws Exception {
        app = context.getApplicationContext();
        String title=record.optString("pack","MOSS Image SFT").replaceAll("[\\p{Cntrl}]"," ").trim();
        packName=title.substring(0,Math.min(100,title.length()));
        profile = MemoryProfiles.normalize(record.optString("profile", "16"));
        JSONArray packs = record.optJSONArray("installed");
        if (packs == null) installed.add("moss_t2i_api");
        else for(int i=0;i<packs.length() && i<40;i++) {
            String id=packs.optString(i);
            if(id.matches("[a-z0-9_]{1,80}")) installed.add(id);
        }
        mailbox = record.optString("mailbox", "");
        document = record.has("document") ? Uri.parse(record.getString("document")) : null;
        if (document == null) {
            if (!mailbox.matches("[A-Za-z0-9_-]{10,160}")) throw new IOException("Arquivo de sessão inválido.");
        } else if (!mailbox.isEmpty() || !"content".equals(document.getScheme()) ||
                !"com.google.android.apps.docs.storage".equals(document.getAuthority()) ||
                !android.provider.DocumentsContract.isDocumentUri(app, document)) {
            throw new IOException("Arquivo do Drive inválido.");
        }
        session = record.getString("session");
        account = record.getString("account");
        runtime = record.getString("runtime");
        token = record.getString("token");
        if (!session.matches("[a-f0-9]{32}") || account.isEmpty() || !token.matches("[a-zA-Z0-9_-]{43}"))
            throw new IOException("Conta ou convite do Colab inválido.");
        runtimePath(runtime);

    }
    JSONObject json() throws Exception {
        return new JSONObject().put("pack",packName).put("profile",profile).put("installed",new JSONArray(installed)).put("session",session).put("account",account).put("runtime",runtime).put("token",token).put("document",document == null ? null : document.toString()).put("mailbox",mailbox);
    }
    String origin() { return "https://" + session + ".colab.bwdacc.invalid"; }
    static Uri invite(String text) throws IOException {
        Uri uri = Uri.parse(text);
        if (text.length() > 480 || !text.startsWith(PREFIX) || uri.getFragment()!=null ||
                !uri.getQueryParameterNames().equals(new HashSet<>(Arrays.asList("v","session","ticket","expires","file"))))
            throw new IOException("Convite do Colab inválido.");
        for (String key : uri.getQueryParameterNames())
            if (uri.getQueryParameters(key).size()!=1) throw new IOException("Convite do Colab inválido.");
        if (!"3".equals(uri.getQueryParameter("v")) || !uri.getQueryParameter("file").matches("[A-Za-z0-9_-]{10,160}") || !uri.getQueryParameter("session").matches("[a-f0-9]{32}")
                || !uri.getQueryParameter("ticket").matches("[a-zA-Z0-9_-]{43}")
                || !uri.getQueryParameter("expires").matches("[0-9]{10}"))
            throw new IOException("Convite do Colab inválido.");
        long seconds = Long.parseLong(uri.getQueryParameter("expires")) - System.currentTimeMillis()/1000;
        if (seconds < -15 || seconds > 630) throw new IOException("Gere um novo convite no notebook.");
        return uri;
    }
    private static String runtimePath(String name) throws IOException {
        if (!name.startsWith("runtimes/")) throw new IOException("Recurso de sessão inesperado do Google.");
        String id = name.substring("runtimes/".length());
        if (id.isEmpty() || id.length() > 512 || id.equals(".") || id.equals("..")
                || !id.matches("[A-Za-z0-9._~:=+-]+"))
            throw new IOException("Formato do identificador de sessão não reconhecido.");
        return "/" + Uri.encode(id);
    }
    private static HttpsURLConnection http(String address, String method) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection)new URL(address).openConnection();
        c.setConnectTimeout(12000); c.setReadTimeout(25000);
        c.setUseCaches(false); c.setInstanceFollowRedirects(false); c.setRequestMethod(method);
        return c;
    }
    static byte[] read(InputStream input, int limit) throws IOException {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192]; int n;
            while ((n=in.read(chunk))!=-1) {
                if (n>limit-out.size()) throw new IOException("Resposta do Colab maior que o limite.");
                out.write(chunk,0,n);
            }
            return out.toByteArray();
        }
    }
    private static JSONObject api(Context context, Account account, String path, Activity consent) throws Exception {
        AccountManager manager = AccountManager.get(context);
        for (int i=0; i<2; i++) {
            String bearer;
            if (consent!=null) {
                Bundle result = manager.getAuthToken(account,SCOPE,null,consent,null,null).getResult();
                bearer = result.getString(AccountManager.KEY_AUTHTOKEN);
            } else bearer = manager.blockingGetAuthToken(account,SCOPE,false);
            if (bearer==null || bearer.isEmpty()) throw new IOException("Autorize o bwdacc na sua conta Google.");
            HttpsURLConnection c = http(API+path,"GET");
            try {
                c.setRequestProperty("Authorization","Bearer "+bearer);
                int status=c.getResponseCode();
                if (status==401 && i==0) { manager.invalidateAuthToken("com.google",bearer); continue; }
                if (status!=200) throw new IOException("Google Colab HTTP "+status+". Confira a conta, o acesso de teste e a sessão.");
                return new JSONObject(new String(read(c.getInputStream(),1024*1024),StandardCharsets.UTF_8));
            } finally { c.disconnect(); }
        }
        throw new IOException("Autorização do Colab expirada.");
    }
    private synchronized void use(JSONObject info) throws Exception {
        if (info.optString("url").isEmpty() || info.optString("token").isEmpty())
            throw new IOException("Google não forneceu endereço e credencial de leitura para esta sessão.");
        URI host = new URI(info.getString("url"));
        String hostname = host.getHost() == null ? "" : host.getHost().toLowerCase(Locale.US);
        if (!"https".equals(host.getScheme()) || host.getHost()==null || host.getUserInfo()!=null ||
                (host.getPort()!=-1 && host.getPort()!=443) || host.getQuery()!=null || host.getFragment()!=null ||
                !(host.getHost().endsWith(".googleusercontent.com") || hostname.equals("r.colab.dev") || hostname.endsWith(".r.colab.dev") || hostname.equals("colab.research.google.com") || hostname.endsWith(".colab.research.google.com")
                  || host.getHost().endsWith(".colab.google")))
            throw new IOException("Domínio de sessão não reconhecido: " + hostname.replaceFirst("^.*?([^.]+[.][^.]+[.][^.]+)$", "$1")
                    + " (porta " + host.getPort() + ").");
        String value = info.getString("token");
        if (value.isEmpty()) throw new IOException("O Google não forneceu acesso à sessão.");
        url = host.toASCIIString().replaceAll("/+$","");
        runtimeToken=value;
        refreshAt = java.time.Instant.parse(info.getString("expireTime")).toEpochMilli()-30000;
    }
    synchronized HttpsURLConnection file(String suffix) throws Exception {
        if (!suffix.matches("session|[a-f0-9]{32}\\.(done|out)")) throw new IOException("Arquivo de sessão inválido.");
        if (url==null || System.currentTimeMillis()>=refreshAt)
            use(api(app,new Account(account,"com.google"),runtimePath(runtime),null).getJSONObject("connectionInfo"));
        HttpsURLConnection c = http(url+"/files/content/bwdacc-"+session+"/"+suffix,"GET");
        c.setRequestProperty("X-Colab-Runtime-Proxy-Token",runtimeToken);
        return c;
    }
    byte[] get(String suffix, int limit) throws Exception {
        for (int attempt = 0; ; attempt++) {
            HttpsURLConnection c = file(suffix);
            try {
                int status = c.getResponseCode();
                if (status == 404) return null;
                if ((status == 502 || status == 503 || status == 504) && attempt < 2) continue;
                if (status != 200) throw new IOException("Leitura da sessão do Colab: HTTP " + status);
                return read(c.getInputStream(), limit);
            } catch (SocketTimeoutException | UnknownHostException | ConnectException transientFailure) {
                if (attempt >= 2) throw new IOException("A rede não respondeu ao ler a confirmação do Colab.", transientFailure);
            } finally { c.disconnect(); }
            Thread.sleep(600L * (attempt + 1));
        }
    }
    void releaseDocument() {
        if (document == null) return;
        try {
            app.getContentResolver().releasePersistableUriPermission(document,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (SecurityException alreadyReleased) { }
    }
    private byte[] drive(byte[] data, Activity consent) throws Exception {
        AccountManager manager = AccountManager.get(app);
        Account owner = new Account(account, "com.google");
        boolean write = data != null;
        String route = write ? "https://www.googleapis.com/upload/drive/v3/files/" + mailbox + "?uploadType=media&fields=id"
                : "https://www.googleapis.com/drive/v3/files/" + mailbox + "?fields=id,ownedByMe,trashed,mimeType,appProperties";
        for (int attempt = 0; attempt < 2; attempt++) {
            String bearer = consent == null ? manager.blockingGetAuthToken(owner, DRIVE_SCOPE, false)
                    : manager.getAuthToken(owner, DRIVE_SCOPE, null, consent, null, null).getResult().getString(AccountManager.KEY_AUTHTOKEN);
            if (bearer == null) throw new IOException("Autorize o arquivo do bwdacc no Google.");
            HttpsURLConnection c = http(route, write ? "PATCH" : "GET");
            try {
                c.setRequestProperty("Authorization", "Bearer " + bearer);
                if (write) {
                    c.setRequestProperty("Content-Type", "application/json");
                    c.setDoOutput(true);
                    c.setFixedLengthStreamingMode(data.length);
                    try (OutputStream out = c.getOutputStream()) { out.write(data); }
                }
                int status = c.getResponseCode();
                if (status == 401 && attempt == 0) { manager.invalidateAuthToken("com.google", bearer); continue; }
                if (status != 200) throw new IOException("Acesso ao arquivo privado do bwdacc: HTTP " + status);
                return read(c.getInputStream(), 16384);
            } finally { c.disconnect(); }
        }
        throw new IOException("Autorização do Drive expirada.");
    }
    private void verifyMailbox(Activity consent) throws Exception {
        JSONObject info = new JSONObject(new String(drive(null, consent), StandardCharsets.UTF_8));
        if (!mailbox.equals(info.optString("id")) || !info.optBoolean("ownedByMe") || info.optBoolean("trashed") ||
                !"application/json".equals(info.optString("mimeType")) || info.optJSONObject("appProperties") == null ||
                !session.equals(info.getJSONObject("appProperties").optString("bwdaccSession")))
            throw new IOException("O arquivo não pertence a esta sessão do bwdacc.");
    }
    int submit(String key, JSONObject fields, byte[] body, int timeout) throws Exception {
        synchronized (INBOX_LOCK) {
            boolean pairing = "/pair".equals(fields.getString("path"));
            fields.put("issued", System.currentTimeMillis() / 1000);
            if (body != null) fields.put("body", Base64.encodeToString(body, Base64.NO_WRAP));
            byte[] iv = new byte[12];
            new SecureRandom().nextBytes(iv);
            byte[] secret = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"), new GCMParameterSpec(128, iv));
            cipher.updateAAD((session + "/" + key).getBytes(StandardCharsets.US_ASCII));
            byte[] encrypted = cipher.doFinal(fields.toString().getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream packet = new ByteArrayOutputStream();
            packet.write(iv);
            packet.write(encrypted);
            JSONObject envelope = new JSONObject().put("bwdacc", 2).put("session", session)
                    .put("id", key).put("pair", pairing)
                    .put("payload", Base64.encodeToString(packet.toByteArray(), Base64.NO_WRAP));
            byte[] message = envelope.toString().getBytes(StandardCharsets.UTF_8);
            if (message.length > 3 * 1024 * 1024) throw new IOException("Pedido grande demais para o arquivo do Colab.");
            if (document == null) {
                drive(message, null);
            } else try (OutputStream out = app.getContentResolver().openOutputStream(document, "wt")) {
                if (out == null) throw new IOException("O Drive não abriu o arquivo para escrita.");
                out.write(message);
            }
            long deadline = android.os.SystemClock.elapsedRealtime() + Math.max(90000, Math.min(timeout, 120000));
            Thread.sleep(1500);
            int delay = 1000;
            do {
                byte[] done = get(key + ".done", 1024);
                if (done != null) return new JSONObject(new String(done, StandardCharsets.UTF_8)).getInt("status");
                Thread.sleep(delay);
                delay = Math.min(3000, delay + 500);
            } while (android.os.SystemClock.elapsedRealtime() < deadline);
            throw new IOException("O notebook não confirmou o pedido. Confira o Drive e a fila antes de repetir.");
        }
    }
    static ColabSession pair(Activity activity, Account account, Uri invitation, String device, java.util.function.Consumer<String> progress) throws Exception {
        progress.accept("Localizando a sessão na sua conta Google…");
        JSONArray list=api(activity,account,"",activity).optJSONArray("runtimes");
        String id=invitation.getQueryParameter("session");
        String ticket=invitation.getQueryParameter("ticket");
        for(int i=0;list!=null && i<list.length();i++){
            JSONObject entry=list.getJSONObject(i);
            if (!entry.has("connectionInfo")) {
                entry=api(activity,account,runtimePath(entry.getString("name")),null);
                if (!entry.has("connectionInfo")) continue;
            }
            JSONObject record=new JSONObject().put("session",id).put("account",account.name)
                    .put("runtime",entry.getString("name")).put("token",ticket).put("mailbox",invitation.getQueryParameter("file"));
            ColabSession candidate=new ColabSession(activity,record);
            candidate.use(entry.getJSONObject("connectionInfo"));
            progress.accept("Lendo o identificador da sessão no Colab…");
            byte[] marker=candidate.get("session",128);
            if(marker==null || !new String(marker,StandardCharsets.US_ASCII).equals(id))continue;
            progress.accept("Conferindo o arquivo privado do bwdacc…");
            candidate.verifyMailbox(activity);
            String key=UUID.randomUUID().toString().replace("-","");
            progress.accept("Aguardando a confirmação do notebook…");
            int status=candidate.submit(key,new JSONObject().put("method","POST").put("path","/pair")
                    .put("ticket",ticket).put("device",device),null,90000);
            if(status!=200)throw new IOException("Convite expirado ou recusado. Gere outro no notebook.");
            progress.accept("Recebendo a confirmação no celular…");
            byte[] result=candidate.get(key+".out",2048);
            if(result==null)throw new IOException("Resposta de pareamento indisponível.");
            JSONObject details=new JSONObject(new String(result,StandardCharsets.UTF_8));
            record.put("pack",details.optString("pack","MOSS Image SFT")).put("token",details.getString("token")).put("profile",details.optString("profile","16")).put("installed",details.optJSONArray("installed"));
            ColabSession paired=new ColabSession(activity,record);
            paired.use(entry.getJSONObject("connectionInfo"));
            return paired;
        }
        throw new IOException("A conta Google escolhida não encontrou esta sessão. Confira o notebook e a conta.");
    }
}
