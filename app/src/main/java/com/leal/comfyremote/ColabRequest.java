package com.leal.comfyremote;

import java.io.*;
import java.net.*;
import java.util.UUID;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Adapts the existing Comfy request paths to files in the authorized Colab session. */
final class ColabRequest extends HttpURLConnection {
    private final ColabSession session;
    private final String key=UUID.randomUUID().toString().replace("-","");
    private HttpsURLConnection download;
    private ByteArrayOutputStream upload;
    private boolean attempted;
    ColabRequest(ColabSession session, URL target) {
        super(target);
        this.session=session;
    }
    private static final int CHUNK = 1024 * 1024;
    private final String transfer = UUID.randomUUID().toString().replace("-", "");
    private long sent;
    private OutputStream writer;
    private boolean failed;

    private void flushPart() throws IOException {
        if (upload.size() == 0) return;
        try {
            JSONObject part = new JSONObject().put("method", "POST").put("path", "/bwdacc/chunk")
                    .put("transfer", transfer).put("offset", sent).put("token", session.token);
            int status = session.submit(UUID.randomUUID().toString().replace("-", ""), part, upload.toByteArray(), getReadTimeout());
            if (status != 200) throw new IOException("Falha no envio da referência: HTTP " + status);
            sent += upload.size();
            upload.reset();
        } catch (Exception error) { failed = true; throw new IOException(error.getMessage(), error); }
    }

    @Override public OutputStream getOutputStream() throws IOException {
        if (attempted || failed) throw new IOException("Envio encerrado.");
        if (writer != null) return writer;
        upload = new ByteArrayOutputStream();
        boolean media = "/upload/image".equals(url.getFile());
        writer = new OutputStream() {
            @Override public void write(int value) throws IOException { write(new byte[]{(byte)value}, 0, 1); }
            @Override public void write(byte[] bytes,int start,int count) throws IOException {
                if (attempted || failed) throw new IOException("Envio encerrado.");
                if (count > (media ? 256L * CHUNK : CHUNK) - sent - upload.size()) {
                    failed = true;
                    throw new IOException(media ? "Use uma referência menor que 256 MB." : "O workflow ultrapassa 1 MB.");
                }
                while (count > 0) {
                    if (upload.size() == CHUNK) flushPart();
                    int n = Math.min(count, CHUNK - upload.size());
                    upload.write(bytes, start, n);
                    start += n;
                    count -= n;
                }
            }
        };
        return writer;
    }
    @Override public void connect() throws IOException {
        if(connected)return;
        if(attempted || failed)throw new IOException("Pedido já enviado. Confira a fila.");
        attempted=true;
        try{
            if(sent != 0) flushPart();
            String mime=getRequestProperty("Content-Type");
            JSONObject message=new JSONObject().put("method",method).put("path",url.getFile())
                    .put("token",session.token).put("type",mime==null?"":mime);
            if(sent != 0) message.put("transfer", transfer).put("offset", sent);
            responseCode=session.submit(key,message,upload == null || sent != 0 ? null : upload.toByteArray(),getReadTimeout());
            connected=true;
        }catch(Exception failure){throw new IOException(failure.getMessage(),failure);}
    }
    @Override public int getResponseCode() throws IOException {connect();return responseCode;}
    private InputStream body() throws IOException {
        try{
            connect();
            if(download==null)download=session.file(key+".out");
            return download.getInputStream();
        }catch(Exception failure){throw new IOException(failure.getMessage(),failure);}
    }
    @Override public InputStream getInputStream() throws IOException {
        if(getResponseCode()>=400)throw new IOException("Colab HTTP "+responseCode);
        return body();
    }
    @Override public InputStream getErrorStream(){
        try{return body();}catch(IOException unavailable){return new ByteArrayInputStream(new byte[0]);}
    }
    @Override public void disconnect(){if(download!=null)download.disconnect();}
    @Override public boolean usingProxy(){return false;}
}
