package com.hbf.hyperui;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 通过 su 执行 root 命令。 */
public final class Root {

    public interface Callback {
        void onResult(boolean ok, String output);
    }

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();

    private Root() {
    }

    public static void runAsync(final String command, final Callback callback) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String out;
                boolean ok;
                Process p = null;
                try {
                    p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
                    try {
                        OutputStreamWriter w = new OutputStreamWriter(p.getOutputStream());
                        w.write("exit\n");
                        w.flush();
                    } catch (Exception ignored) {
                    }
                    StringBuilder sb = new StringBuilder();
                    BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                    int code = p.waitFor();
                    ok = code == 0;
                    out = sb.toString().trim();
                } catch (Throwable t) {
                    ok = false;
                    out = String.valueOf(t);
                } finally {
                    if (p != null) {
                        p.destroy();
                    }
                }
                final boolean fok = ok;
                final String fout = out;
                if (callback != null) {
                    MainActivity.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onResult(fok, fout);
                        }
                    });
                }
            }
        });
    }
}