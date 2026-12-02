package com.example.loadbalancer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;


public class L4Proxy implements Runnable {
    private final int port;
    private final BackendPool pool;
    private volatile boolean running = false;

    public L4Proxy(int port, BackendPool pool) {
        this.port = port;
        this.pool = pool;
    }

    @Override
    public void run() {
        running = true;
        try (ServerSocket ss = new ServerSocket()) {
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port));
            System.out.println("[L4] Listening on :" + port + ", backends=" + pool.backends);
            while (running) {
                Socket client = ss.accept();
                String backend = pool.pick();
                if (backend == null) {
                    client.close();
                    continue;
                }
                new Thread(() -> relay(client, backend)).start();
            }
        } catch (IOException e) {
            if (running) e.printStackTrace();
        }
    }

    private void relay(Socket client, String backend) {
        String[] parts = backend.split(":");
        try (Socket upstream = new Socket(parts[0], Integer.parseInt(parts[1]))) {
            ReadableByteChannel in1 = Channels.newChannel(client.getInputStream());
            WritableByteChannel out1 = Channels.newChannel(upstream.getOutputStream());
            ReadableByteChannel in2 = Channels.newChannel(upstream.getInputStream());
            WritableByteChannel out2 = Channels.newChannel(client.getOutputStream());

            Thread t1 = new Thread(() -> pump(in1, out1));
            Thread t2 = new Thread(() -> pump(in2, out2));
            t1.start(); t2.start();
            try { t1.join(); t2.join(); } catch (InterruptedException ignored) {}
        } catch (Exception e) {
            pool.markUnhealthy(backend);
        } finally {
            try { client.close(); } catch (Exception ignored) {}
        }
    }

    private void pump(ReadableByteChannel src, WritableByteChannel dst) {
        ByteBuffer buf = ByteBuffer.allocate(65536);
        try {
            while (src.read(buf) > 0) {
                buf.flip();
                while (buf.hasRemaining()) {
                    dst.write(buf);
                }
                buf.clear();
            }
        } catch (IOException ignored) {}
    }

    public void stop() { running = false; }
}
