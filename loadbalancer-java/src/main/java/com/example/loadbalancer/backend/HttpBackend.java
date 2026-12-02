package com.example.loadbalancer.backend;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.StringTokenizer;


public class HttpBackend {
    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8081;
        String id = args.length > 1 ? args[1] : "backend-" + port;
        try (ServerSocket ss = new ServerSocket()) {
            ss.setReuseAddress(true);
            ss.bind(new java.net.InetSocketAddress(port));
            System.out.println("[backend] " + id + " on :" + port);
            while (true) {
                Socket client = ss.accept();
                new Thread(() -> handle(client, id)).start();
            }
        }
    }

    private static void handle(Socket client, String id) {
        try (Socket c = client) {
            c.setSoTimeout(10000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(c.getInputStream()));
            OutputStream out = c.getOutputStream();
            String requestLine = reader.readLine();
            if (requestLine == null) return;

            StringTokenizer st = new StringTokenizer(requestLine);
            String method = st.nextToken();
            String path = st.nextToken() != null ? st.nextToken() : "/";

            String host = "";
            String line;
            while (!(line = reader.readLine()).isEmpty()) {
                if (line.toLowerCase().startsWith("host:")) {
                    host = line.substring(line.indexOf(':') + 1).trim();
                }
            }

            String body = "Backend: " + id + "\n"
                    + "Path: " + path + "\n"
                    + "Method: " + method + "\n"
                    + "Host: " + host + "\n"
                    + "X-Forwarded-For: " + client.getInetAddress().getHostAddress() + "\n";
            byte[] bytes = body.getBytes();

            PrintWriter pw = new PrintWriter(out);
            pw.print("HTTP/1.1 200 OK\r\n");
            pw.print("Content-Type: text/plain\r\n");
            pw.print("Content-Length: " + bytes.length + "\r\n");
            pw.print("X-Backend-Id: " + id + "\r\n");
            pw.print("Connection: close\r\n");
            pw.print("\r\n");
            pw.flush();
            out.write(bytes);
            out.flush();
        } catch (IOException ignored) {}
    }
}
