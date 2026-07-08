package com.inventory.server;

import com.inventory.shared.Product;
import com.inventory.shared.Message;
import com.inventory.shared.MessageType;

import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ServerMain {
    
    public static ConcurrentHashMap<String, Product> inventoryDb = new ConcurrentHashMap<>();
    private static final ExecutorService threadPool = Executors.newCachedThreadPool();

    public static void main(String[] args) {
        inventoryDb.put("P001", new Product("P001", "MacBook Pro", 10, 1999.99));
        inventoryDb.put("P002", new Product("P002", "iPhone 15", 50, 999.99));

        int port = 8888;

        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Master Server started successfully! Listening on port: " + port);

            while (true) {
                Socket clientSocket = serverSocket.accept();
                System.out.println("New client connected: " + clientSocket.getInetAddress());
                threadPool.execute(new ClientHandler(clientSocket));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

class ClientHandler implements Runnable {
    private Socket socket;

    public ClientHandler(Socket socket) {
        this.socket = socket;
    }

    @Override
    public void run() {
        try (
            ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
            ObjectInputStream in = new ObjectInputStream(socket.getInputStream())
        ) {
            while (true) {
                Message reqMsg = (Message) in.readObject();
                if (reqMsg == null) break;

                System.out.println("Received request from client [" + reqMsg.getClientId() + "]: " + reqMsg.getType());

                Message resMsg = new Message(MessageType.QUERY_STOCK_RES, reqMsg.getClientId(), "Request received by server.");
                out.writeObject(resMsg);
                out.flush();
            }
        } catch (Exception e) {
            System.out.println("Client disconnected or error occurred: " + e.getMessage());
        }
    }
}
