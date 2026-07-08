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
    
    // 【新增】调度核心：基于优先级的阻塞队列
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

        // 【新增】启动 3 个后台工人线程，专门负责按照优先级处理任务队列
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
                // 前台接待员只负责接单
                threadPool.execute(new ClientHandler(clientSocket));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

// 【新增】任务对象：实现 Comparable 以支持优先级排序
class RequestTask implements Comparable<RequestTask> {
    Message reqMsg;
    ObjectOutputStream out;
    int priority;

    public RequestTask(Message reqMsg, ObjectOutputStream out) {
        this.reqMsg = reqMsg;
        this.out = out;
        
        // 核心调度策略：购买请求优先级最高 (数值越小优先级越高)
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

// 客户端接待员：只接收消息并放进调度队列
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
                
                // 将任务打包并投入优先级队列，由后台 Scheduler 处理
                ServerMain.taskQueue.put(new RequestTask(reqMsg, out));
                System.out.println("Task queued: [" + reqMsg.getType() + "] from " + reqMsg.getClientId());
            }
        } catch (Exception e) {
            System.out.println("Client disconnected.");
        }
    }
}

// 【新增】后台处理员：从优先级队列里拿出最重要的任务进行处理（包含之前的核心业务逻辑）
class WorkerThread implements Runnable {
    @Override
    public void run() {
        while (true) {
            try {
                // take() 方法会自动拿出优先级最高的任务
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
                    // 同步发送响应给客户端，防止多个线程同时向同一个客户端写数据导致流混乱
                    synchronized (out) {
                        out.writeObject(resMsg);
                        out.flush();
                    }
                }
            } catch (Exception e) {
                // 忽略个别任务异常，保证后台线程继续运行
            }
        }
    }
}
