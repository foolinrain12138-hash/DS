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

        public static void replicateToSlave(Product updatedProduct) {
        threadPool.execute(() -> {
            try (Socket socket = new Socket("127.0.0.1", 8889);
                 ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
                 ObjectInputStream in = new ObjectInputStream(socket.getInputStream())) {
                
                Message syncMsg = new Message(MessageType.SYNC_REQ, "MASTER_SERVER", updatedProduct);
                out.writeObject(syncMsg);
                out.flush();
                System.out.println("Replication success: " + updatedProduct.getProductId());
            } catch (Exception e) {
                System.out.println("Replication failed. Slave Server might be down.");
            }
        });
    }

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

                System.out.println("Received [" + reqMsg.getType() + "] from client: " + reqMsg.getClientId());
                Message resMsg = null;

                switch (reqMsg.getType()) {
                    case QUERY_STOCK_REQ:
                        String queryProductId = (String) reqMsg.getPayload();
                        Product queriedProduct = ServerMain.inventoryDb.get(queryProductId);
                        
                        if (queriedProduct != null) {
                            resMsg = new Message(MessageType.QUERY_STOCK_RES, reqMsg.getClientId(), queriedProduct);
                        } else {
                            resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "Product not found.");
                            resMsg.setSuccess(false);
                        }
                        break;

                    case PURCHASE_REQ:
                        Product clientProductData = (Product) reqMsg.getPayload();
                        String buyProductId = clientProductData.getProductId();
                        Product serverProduct = ServerMain.inventoryDb.get(buyProductId);

                        if (serverProduct == null) {
                            resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "Product not found.");
                            resMsg.setSuccess(false);
                            break;
                        }

                        synchronized (serverProduct) {
                            if (serverProduct.getVersion() != clientProductData.getVersion()) {
                                resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "Version conflict! Data modified by another user. Please refresh.");
                                resMsg.setSuccess(false);
                            } else if (serverProduct.getStockQuantity() <= 0) {
                                resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "Out of stock.");
                                resMsg.setSuccess(false);
                            } else {
                                serverProduct.setStockQuantity(serverProduct.getStockQuantity() - 1);
                                serverProduct.incrementVersion();

                                ServerMain.replicateToSlave(serverProduct);
                                
                                resMsg = new Message(MessageType.PURCHASE_RES, reqMsg.getClientId(), "Purchase successful! New Stock: " + serverProduct.getStockQuantity());
                            }
                        }
                        break;

                    default:
                        resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "Unsupported request type.");
                        resMsg.setSuccess(false);
                        break;
                }

                if (resMsg != null) {
                    out.writeObject(resMsg);
                    out.flush();
                }
            }
        } catch (Exception e) {
            System.out.println("Client disconnected.");
        }
    }
}
