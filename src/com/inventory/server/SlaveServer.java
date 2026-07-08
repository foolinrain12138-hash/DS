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

public class SlaveServer {

    public static ConcurrentHashMap<String, Product> inventoryDb = new ConcurrentHashMap<>();
    private static final ExecutorService threadPool = Executors.newCachedThreadPool();

    public static void main(String[] args) {
        inventoryDb.put("P001", new Product("P001", "MacBook Pro", 10, 1999.99));
        inventoryDb.put("P002", new Product("P002", "iPhone 15", 50, 999.99));

        int port = 8889;

        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Slave Server started successfully! Listening on port: " + port);

            while (true) {
                Socket clientSocket = serverSocket.accept();
                threadPool.execute(new SlaveClientHandler(clientSocket));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

class SlaveClientHandler implements Runnable {
    private Socket socket;

    public SlaveClientHandler(Socket socket) {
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

                Message resMsg = null;

                switch (reqMsg.getType()) {
                    case QUERY_STOCK_REQ:
                        String queryProductId = (String) reqMsg.getPayload();
                        Product queriedProduct = SlaveServer.inventoryDb.get(queryProductId);
                        
                        if (queriedProduct != null) {
                            resMsg = new Message(MessageType.QUERY_STOCK_RES, reqMsg.getClientId(), queriedProduct);
                        } else {
                            resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "Product not found on Slave.");
                            resMsg.setSuccess(false);
                        }
                        break;

                    case SYNC_REQ:
                        Product syncProduct = (Product) reqMsg.getPayload();
                        SlaveServer.inventoryDb.put(syncProduct.getProductId(), syncProduct);
                        System.out.println("Data replicated from Master for product: " + syncProduct.getProductId());
                        break;

                    default:
                        resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "Slave Server is read-only.");
                        resMsg.setSuccess(false);
                        break;
                }

                if (resMsg != null) {
                    out.writeObject(resMsg);
                    out.flush();
                }
            }
        } catch (Exception e) {
            
        }
    }
}
