package com.inventory.client;

import com.inventory.shared.Message;
import com.inventory.shared.MessageType;
import com.inventory.shared.Product; // 记得导入 Product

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
    
    // 缓存当前查询到的最新商品信息，用于乐观锁校验
    private Product currentProduct = null;

    public ClientMain() {
        setTitle("库存系统客户端 (Inventory Client)");
        setSize(600, 400);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));

        // 顶部面板
        JPanel topPanel = new JPanel(new FlowLayout());
        topPanel.add(new JLabel("Server Address:"));
        txtServerAddress = new JTextField("localhost", 10);
        topPanel.add(txtServerAddress);
        topPanel.add(new JLabel("Port Number:"));
        txtPort = new JTextField("8888", 5); // 默认改为队友的8888端口
        topPanel.add(txtPort);
        topPanel.add(new JLabel("Username:"));
        txtUsername = new JTextField(10);
        topPanel.add(txtUsername);
        add(topPanel, BorderLayout.NORTH);

        // 左侧操作面板
        JPanel leftPanel = new JPanel(new GridLayout(3, 1, 5, 5));
        leftPanel.setPreferredSize(new Dimension(120, 0));
        btnLogin = new JButton("Login");
        btnLogout = new JButton("Logout");
        btnStockCheck = new JButton("StockCheck");
        btnLogout.setEnabled(false);
        btnStockCheck.setEnabled(false);
        leftPanel.add(btnLogin);
        leftPanel.add(btnLogout);
        leftPanel.add(btnStockCheck);
        add(leftPanel, BorderLayout.WEST);

        // 中央控制台
        txtConsole = new JTextArea();
        txtConsole.setEditable(false);
        txtConsole.setLineWrap(true);
        JScrollPane scrollPane = new JScrollPane(txtConsole);
        add(scrollPane, BorderLayout.CENTER);

        // 底部面板
        JPanel bottomPanel = new JPanel(new FlowLayout());
        bottomPanel.add(new JLabel("Product ID:"));
        txtProduct = new JTextField(8);
        bottomPanel.add(txtProduct);
        bottomPanel.add(new JLabel("Number:"));
        txtNumber = new JTextField("0", 5);
        bottomPanel.add(txtNumber);
        btnOrder = new JButton("Order");
        btnOrder.setEnabled(false);
        bottomPanel.add(btnOrder);
        add(bottomPanel, BorderLayout.SOUTH);

        setupActionListeners();
    }

    private void setupActionListeners() {
        btnLogin.addActionListener(e -> {
            String username = txtUsername.getText().trim();
            if (username.isEmpty()) {
                appendLog("系统提示：请输入用户名！");
                return;
            }
            connectToServer();
        });

        btnLogout.addActionListener(e -> disconnectFromServer());

        btnStockCheck.addActionListener(e -> {
            if (!isConnected) return;
            String productId = txtProduct.getText().trim();
            if (productId.isEmpty()) {
                appendLog("系统提示：查库存前，请先在下方输入 Product ID (如: P001)！");
                return;
            }
            Message msg = new Message(MessageType.QUERY_STOCK_REQ, txtUsername.getText(), productId);
            sendMessage(msg);
            appendLog("客户端：正在查询商品 " + productId + " 的库存...");
        });

        btnOrder.addActionListener(e -> {
            if (!isConnected) return;
            String productId = txtProduct.getText().trim();
            String numberStr = txtNumber.getText().trim();
            
            if (productId.isEmpty() || numberStr.isEmpty()) {
                appendLog("系统提示：请输入有效的商品ID和数量！");
                return;
            }
            
            // 乐观锁保护：强制要求先查库存
            if (currentProduct == null || !currentProduct.getProductId().equals(productId)) {
                appendLog("系统提示：触发乐观锁保护！请先点击 StockCheck 查询最新库存，获取数据版本号后再下单！");
                return;
            }
            
            try {
                int buyAmount = Integer.parseInt(numberStr);
                // 【安全修复】拦截负数和零的购买数量（客户端防君子）
                if (buyAmount <= 0) {
                    appendLog("系统提示：非法输入！购买数量必须大于 0！");
                    return;
                }

                // 【联合升级】将商品对象和购买数量一起打包进 Object 数组发送给服务器
                Object[] payloadData = new Object[]{currentProduct, buyAmount};
                Message msg = new Message(MessageType.PURCHASE_REQ, txtUsername.getText(), payloadData);
                sendMessage(msg);
                appendLog("客户端：向服务器发送购买请求 - " + productId + " 数量: " + buyAmount + " (携带数据版本号: v" + currentProduct.getVersion() + ")");
            } catch (NumberFormatException ex) {
                appendLog("系统提示：数量必须是整数！");
            }
        });
    }

    private void connectToServer() {
        try {
            String ip = txtServerAddress.getText().trim();
            int port = Integer.parseInt(txtPort.getText().trim());
            
            appendLog("正在连接服务器 " + ip + ":" + port + "...");
            socket = new Socket(ip, port);
            
            out = new ObjectOutputStream(socket.getOutputStream());
            in = new ObjectInputStream(socket.getInputStream());
            isConnected = true;
            
            btnLogin.setEnabled(false);
            txtUsername.setEditable(false);
            btnLogout.setEnabled(true);
            btnStockCheck.setEnabled(true);
            btnOrder.setEnabled(true);
            appendLog("系统提示：连接成功！已登录为: " + txtUsername.getText());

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
            currentProduct = null; // 清除缓存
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
                Message response = (Message) in.readObject();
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
        switch (response.getType()) {
            case QUERY_STOCK_RES:
                appendLog("--- 最新库存信息 ---");
                Product p = (Product) response.getPayload();
                currentProduct = p; // 更新本地缓存的商品信息（包含最新版本号）
                appendLog(String.format("商品ID: %s | 名称: %s | 库存: %d | 当前版本号: v%d", 
                        p.getProductId(), p.getProductName(), p.getStockQuantity(), p.getVersion()));
                break;
            case PURCHASE_RES:
                if (response.isSuccess()) {
                    appendLog("✅ 购买成功！" + response.getPayload().toString());
                    currentProduct = null; // 购买成功后清空缓存，强制下次购买前查库存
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
        txtConsole.setCaretPosition(txtConsole.getDocument().getLength());
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            ClientMain client = new ClientMain();
            client.setLocationRelativeTo(null);
            client.setVisible(true);
        });
    }
}