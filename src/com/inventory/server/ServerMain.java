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
import java.util.concurrent.PriorityBlockingQueue;

public class ServerMain {
    
    public static ConcurrentHashMap<String, Product> inventoryDb = new ConcurrentHashMap<>();
    public static PriorityBlockingQueue<RequestTask> taskQueue = new PriorityBlockingQueue<>();
    private static final ExecutorService threadPool = Executors.newCachedThreadPool();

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

    public static void main(String[] args) {
        inventoryDb.put("P001", new Product("P001", "MacBook Pro", 10, 1999.99));
        inventoryDb.put("P002", new Product("P002", "iPhone 15", 50, 999.99));

        for (int i = 0; i < 3; i++) {
            new Thread(new WorkerThread()).start();
        }

        int port = 8888;

        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("Master Server started successfully! Listening on port: " + port);
            System.out.println("Task Scheduler is running...");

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

class RequestTask implements Comparable<RequestTask> {
    Message reqMsg;
    ObjectOutputStream out;
    int priority;

    public RequestTask(Message reqMsg, ObjectOutputStream out) {
        this.reqMsg = reqMsg;
        this.out = out;
        
        if (reqMsg.getType() == MessageType.PURCHASE_REQ) {
            this.priority = 1;
        } else if (reqMsg.getType() == MessageType.QUERY_STOCK_REQ) {
            this.priority = 2;
        } else {
            this.priority = 3;
        }
    }

    @Override
    public int compareTo(RequestTask other) {
        return Integer.compare(this.priority, other.priority);
    }
}

class ClientHandler implements Runnable {
    private Socket socket;

    public ClientHandler(Socket socket) {
        this.socket = socket;
    }

    @Override
    public void run() {
        try {
            ObjectOutputStream out = new ObjectOutputStream(socket.getOutputStream());
            ObjectInputStream in = new ObjectInputStream(socket.getInputStream());
            
            while (true) {
                Message reqMsg = (Message) in.readObject();
                if (reqMsg == null) break;
                
                ServerMain.taskQueue.put(new RequestTask(reqMsg, out));
                System.out.println("Task queued: [" + reqMsg.getType() + "] from " + reqMsg.getClientId());
            }
        } catch (Exception e) {
            System.out.println("Client disconnected.");
        }
    }
}

class WorkerThread implements Runnable {
    @Override
    public void run() {
        while (true) {
            try {
                RequestTask task = ServerMain.taskQueue.take();
                Message reqMsg = task.reqMsg;
                ObjectOutputStream out = task.out;
                
                System.out.println("Processing task: [" + reqMsg.getType() + "] from " + reqMsg.getClientId());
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
                        // 【联合升级】解析客户端发来的数组包裹，提取商品对象和购买数量
                        Object[] payloadData = (Object[]) reqMsg.getPayload();
                        Product clientProductData = (Product) payloadData[0];
                        int buyAmount = (int) payloadData[1];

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
                            } else if (buyAmount <= 0) {
                                // 【安全修复】服务器端终极校验，防止黑客绕过客户端直接发包刷库存（服务器防小人）
                                resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "非法操作：购买数量必须为正数！");
                                resMsg.setSuccess(false);
                            } else if (serverProduct.getStockQuantity() < buyAmount) {
                                // 【联合升级】判断库存是否够扣
                                resMsg = new Message(MessageType.ERROR_RES, reqMsg.getClientId(), "库存不足！当前仅剩: " + serverProduct.getStockQuantity());
                                resMsg.setSuccess(false);
                            } else {
                                // 【联合升级】动态扣减数量
                                serverProduct.setStockQuantity(serverProduct.getStockQuantity() - buyAmount);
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
                    synchronized (out) {
                        out.writeObject(resMsg);
                        out.flush();
                        // 【核心修复】强制清除序列化缓存，确保发送最新的商品状态！
                        out.reset(); 
                    }
                }
            } catch (Exception e) {
                // 忽略个别任务异常
            }
        }
    }
}