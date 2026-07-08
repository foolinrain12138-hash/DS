package com.inventory.client;

import com.inventory.shared.Message;
import com.inventory.shared.MessageType;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;

public class ClientMain extends JFrame {
    // === GUI 组件定义 ===
    private JTextField txtServerAddress, txtPort, txtUsername;
    private JTextField txtProduct, txtNumber;
    private JTextArea txtConsole;
    private JButton btnLogin, btnLogout, btnStockCheck, btnOrder;

    // === 网络通信组件 ===
    private Socket socket;
    private ObjectOutputStream out;
    private ObjectInputStream in;
    private boolean isConnected = false;

    public ClientMain() {
        // 1. 设置主窗口属性
        setTitle("库存系统客户端 (Inventory Client)");
        setSize(600, 400);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));

        // 2. 顶部面板 (服务器信息与用户名)
        JPanel topPanel = new JPanel(new FlowLayout());
        topPanel.add(new JLabel("Server Address:"));
        txtServerAddress = new JTextField("localhost", 10);
        topPanel.add(txtServerAddress);
        
        topPanel.add(new JLabel("Port Number:"));
        txtPort = new JTextField("1500", 5);
        topPanel.add(txtPort);
        
        topPanel.add(new JLabel("Username:"));
        txtUsername = new JTextField(10);
        topPanel.add(txtUsername);
        
        add(topPanel, BorderLayout.NORTH);

        // 3. 左侧操作面板 (登录、登出、查库存)
        JPanel leftPanel = new JPanel(new GridLayout(3, 1, 5, 5));
        leftPanel.setPreferredSize(new Dimension(120, 0));
        
        btnLogin = new JButton("Login");
        btnLogout = new JButton("Logout");
        btnStockCheck = new JButton("StockCheck");
        
        // 初始状态下禁用部分按钮
        btnLogout.setEnabled(false);
        btnStockCheck.setEnabled(false);

        leftPanel.add(btnLogin);
        leftPanel.add(btnLogout);
        leftPanel.add(btnStockCheck);
        
        add(leftPanel, BorderLayout.WEST);

        // 4. 中央控制台面板 (显示日志和信息)
        txtConsole = new JTextArea();
        txtConsole.setEditable(false);
        txtConsole.setLineWrap(true);
        JScrollPane scrollPane = new JScrollPane(txtConsole);
        add(scrollPane, BorderLayout.CENTER);

        // 5. 底部面板 (下单操作)
        JPanel bottomPanel = new JPanel(new FlowLayout());
        bottomPanel.add(new JLabel("Product ID:"));
        txtProduct = new JTextField(8);
        bottomPanel.add(txtProduct);
        
        bottomPanel.add(new JLabel("Number:"));
        txtNumber = new JTextField("0", 5);
        bottomPanel.add(txtNumber);
        
        btnOrder = new JButton("Order");
        btnOrder.setEnabled(false); // 登录前禁用
        bottomPanel.add(btnOrder);
        
        add(bottomPanel, BorderLayout.SOUTH);

        // 6. 绑定按钮点击事件
        setupActionListeners();
    }

    // === 事件监听与逻辑控制 ===
    private void setupActionListeners() {
        // 登录按钮逻辑
        btnLogin.addActionListener(e -> {
            String username = txtUsername.getText().trim();
            if (username.isEmpty()) {
                appendLog("系统提示：请输入用户名！");
                return;
            }
            connectToServer();
        });

        // 登出按钮逻辑
        btnLogout.addActionListener(e -> disconnectFromServer());

        // 查询库存按钮逻辑
        btnStockCheck.addActionListener(e -> {
            if (!isConnected) return;
            // 构建查询消息并发送给服务器
            Message msg = new Message(MessageType.QUERY_STOCK_REQ, txtUsername.getText(), "ALL");
            sendMessage(msg);
            appendLog("客户端：正在查询库存...");
        });

        // 下单按钮逻辑 (触发服务器端的并发与锁定测试)
        btnOrder.addActionListener(e -> {
            if (!isConnected) return;
            String productId = txtProduct.getText().trim();
            String numberStr = txtNumber.getText().trim();
            
            if (productId.isEmpty() || numberStr.isEmpty() || numberStr.equals("0")) {
                appendLog("系统提示：请输入有效的商品ID和数量！");
                return;
            }
            
            // 构建购买消息
            String payload = productId + "," + numberStr; 
            Message msg = new Message(MessageType.PURCHASE_REQ, txtUsername.getText(), payload);
            sendMessage(msg);
            appendLog("客户端：向服务器发送购买请求 - " + productId + " x " + numberStr);
        });
    }

    // === 网络底层方法 ===
    private void connectToServer() {
        try {
            String ip = txtServerAddress.getText().trim();
            int port = Integer.parseInt(txtPort.getText().trim());
            
            appendLog("正在连接服务器 " + ip + ":" + port + "...");
            socket = new Socket(ip, port);
            
            // 获取输入输出流 (务必先建 Output 再建 Input，防止死锁)
            out = new ObjectOutputStream(socket.getOutputStream());
            in = new ObjectInputStream(socket.getInputStream());
            isConnected = true;
            
            // 发送登录验证消息
            Message loginMsg = new Message(MessageType.LOGIN_REQ, txtUsername.getText(), null);
            sendMessage(loginMsg);
            
            // 更新 UI 状态
            btnLogin.setEnabled(false);
            txtUsername.setEditable(false);
            btnLogout.setEnabled(true);
            btnStockCheck.setEnabled(true);
            btnOrder.setEnabled(true);
            appendLog("系统提示：连接成功！已登录为: " + txtUsername.getText());

            // 开启一个独立线程持续监听服务器发来的消息
            new Thread(this::listenForServerMessages).start();
            
        } catch (Exception ex) {
            appendLog("连接失败：" + ex.getMessage());
            appendLog("请确认你的队友（成员B）是否已经启动了服务器程序。");
        }
    }

    private void disconnectFromServer() {
        try {
            isConnected = false;
            if (out != null) out.close();
            if (in != null) in.close();
            if (socket != null) socket.close();
            
            btnLogin.setEnabled(true);
            txtUsername.setEditable(true);
            btnLogout.setEnabled(false);
            btnStockCheck.setEnabled(false);
            btnOrder.setEnabled(false);
            appendLog("系统提示：已断开与服务器的连接。");
            
        } catch (Exception ex) {
            appendLog("断开连接时发生错误: " + ex.getMessage());
        }
    }

    private void sendMessage(Message msg) {
        try {
            out.writeObject(msg);
            out.flush();
        } catch (Exception ex) {
            appendLog("发送消息失败: " + ex.getMessage());
        }
    }

    private void listenForServerMessages() {
        try {
            while (isConnected) {
                // 阻塞等待接收服务器回复的消息
                Message response = (Message) in.readObject();
                // 收到消息后，在主线程更新 GUI 控制台
                SwingUtilities.invokeLater(() -> processServerResponse(response));
            }
        } catch (Exception ex) {
            if (isConnected) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("与服务器的连接异常中断。");
                    disconnectFromServer();
                });
            }
        }
    }

    private void processServerResponse(Message response) {
        // 根据服务器返回的消息类型进行不同的处理
        switch (response.getType()) {
            case QUERY_STOCK_RES:
                appendLog("--- 最新库存信息 ---");
                appendLog(response.getPayload().toString());
                break;
            case PURCHASE_RES:
                if (response.isSuccess()) {
                    appendLog("✅ 购买成功！" + response.getPayload().toString());
                } else {
                    appendLog("❌ 购买失败：" + response.getPayload().toString());
                }
                break;
            case ERROR_RES:
                appendLog("⚠️ 服务器错误：" + response.getPayload().toString());
                break;
            default:
                appendLog("收到服务器未知消息：" + response.getPayload().toString());
                break;
        }
    }

    private void appendLog(String text) {
        txtConsole.append(text + "\n");
        // 自动滚动到最底部
        txtConsole.setCaretPosition(txtConsole.getDocument().getLength());
    }

    // 程序入口点
    public static void main(String[] args) {
        // 确保 GUI 在 Event Dispatch Thread 中创建，避免线程安全问题
        SwingUtilities.invokeLater(() -> {
            ClientMain client = new ClientMain();
            // 居中显示窗口
            client.setLocationRelativeTo(null);
            client.setVisible(true);
        });
    }
}