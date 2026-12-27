package com.shiyas.keyboard;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.UUID;

/** Sends a file to the upload page set in Settings, the way its own web form does: multipart POSTs of
 *  1 MB pieces with the key, the last one answered "OK". The file then sits next to the page. */
public class Uploader {
    static final String KEY_URL = "uploadUrl", KEY_KEY = "uploadKey";
    static final String DEFAULT_URL = "https://eschoolsolutions.xyz/phpmailer/ai/uploadnew.php";
    private static final int CHUNK = 1048576;

    /** Returns the file's link. */
    static String upload(String pageUrl, String key, String name, byte[] data) throws IOException {
        URL page = new URL(pageUrl);
        String id = UUID.randomUUID().toString().replace("-", "");
        int total = Math.max(1, (data.length + CHUNK - 1) / CHUNK);
        String answer = "";
        for (int i = 0; i < total; i++) {
            answer = send(page, new String[][]{{"action", "chunk"}, {"key", key}, {"uploadId", id},
                    {"index", "" + i}, {"total", "" + total}, {"chunk", "" + CHUNK},
                    {"size", "" + data.length}, {"name", name}},
                    data, i * CHUNK, Math.min(CHUNK, data.length - i * CHUNK));
        }
        if (!answer.trim().equals("OK")) throw new IOException("the server did not finish the file: " + shorten(answer));
        URL link = new URL(page, name);
        // The server only says "OK", so make sure the link really is this file and not an older one.
        HttpURLConnection c = (HttpURLConnection) new URL(link + "?check=" + id).openConnection();
        try {
            c.setRequestMethod("HEAD");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            int code = c.getResponseCode();
            long size = c.getContentLength();
            if (code != 200 || size >= 0 && size != data.length)
                throw new IOException("uploaded, but " + name + " on the server is not this picture");
        } finally {
            c.disconnect();
        }
        return link.toString();
    }

    private static String send(URL page, String[][] fields, byte[] data, int from, int length) throws IOException {
        String edge = "----kb" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (String[] f : fields)
            body.write(("--" + edge + "\r\nContent-Disposition: form-data; name=\"" + f[0] + "\"\r\n\r\n"
                    + f[1] + "\r\n").getBytes("UTF-8"));
        body.write(("--" + edge + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"piece\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes("UTF-8"));
        body.write(data, from, length);
        body.write(("\r\n--" + edge + "--\r\n").getBytes("UTF-8"));

        HttpURLConnection c = (HttpURLConnection) page.openConnection();
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + edge);
            c.setFixedLengthStreamingMode(body.size());
            try (OutputStream o = c.getOutputStream()) { body.writeTo(o); }
            int code = c.getResponseCode();
            String text = read(code < 400 ? c.getInputStream() : c.getErrorStream());
            if (code == 403) throw new IOException("wrong key");
            if (code != 200) throw new IOException("server answered " + code + " " + shorten(text));
            return text;
        } finally {
            c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.read(buf)) > 0 && out.size() < 65536) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static String shorten(String s) {
        s = s.trim();
        return s.length() > 80 ? s.substring(0, 80) : s;
    }
}
