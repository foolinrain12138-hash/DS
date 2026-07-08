package com.inventory.client;

import com.inventory.shared.Message;
import com.inventory.shared.MessageType;
import com.inventory.shared.Product;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;

public class ClientMain extends JFrame {
    // === GUI Components ===
    private JTextField txtServerAddress, txtPort, txtUsername;
    private JTextField txtProduct, txtNumber;
    private JTextArea txtConsole;
    private JButton btnLogin, btnLogout, btnStockCheck, btnOrder;

    // === Network Components ===
    private Socket socket;
    private ObjectOutputStream out;
    private ObjectInputStream in;
    private boolean isConnected = false;
    
    // Cache for optimistic locking
    private Product currentProduct = null;

    public ClientMain() {
        setTitle("Inventory Client");
        setSize(600, 400);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));

        // Top Panel
        JPanel topPanel = new JPanel(new FlowLayout());
        topPanel.add(new JLabel("Server Address:"));
        txtServerAddress = new JTextField("localhost", 10);
        topPanel.add(txtServerAddress);
        topPanel.add(new JLabel("Port Number:"));
        txtPort = new JTextField("8888", 5); 
        topPanel.add(txtPort);
        topPanel.add(new JLabel("Username:"));
        txtUsername = new JTextField(10);
        topPanel.add(txtUsername);
        add(topPanel, BorderLayout.NORTH);

        // Left Panel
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

        // Center Console
        txtConsole = new JTextArea();
        txtConsole.setEditable(false);
        txtConsole.setLineWrap(true);
        JScrollPane scrollPane = new JScrollPane(txtConsole);
        add(scrollPane, BorderLayout.CENTER);

        // Bottom Panel
        JPanel bottomPanel = new JPanel(new FlowLayout());
        bottomPanel.add(new JLabel("Product ID:"));
        txtProduct = new JTextField(8);
        bottomPanel.add(txtProduct);
        bottomPanel.add(new JLabel("Quantity:"));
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
                appendLog("System: Please enter a username!");
                return;
            }
            connectToServer();
        });

        btnLogout.addActionListener(e -> disconnectFromServer());

        btnStockCheck.addActionListener(e -> {
            if (!isConnected) return;
            String productId = txtProduct.getText().trim();
            if (productId.isEmpty()) {
                appendLog("System: Please enter a Product ID (e.g., P001) below before checking stock!");
                return;
            }
            Message msg = new Message(MessageType.QUERY_STOCK_REQ, txtUsername.getText(), productId);
            sendMessage(msg);
            appendLog("Client: Checking stock for product " + productId + "...");
        });

        btnOrder.addActionListener(e -> {
            if (!isConnected) return;
            String productId = txtProduct.getText().trim();
            String numberStr = txtNumber.getText().trim();
            
            if (productId.isEmpty() || numberStr.isEmpty()) {
                appendLog("System: Please enter a valid Product ID and Quantity!");
                return;
            }
            
            if (currentProduct == null || !currentProduct.getProductId().equals(productId)) {
                appendLog("System: Optimistic Lock triggered! Please click StockCheck to get the latest version before ordering!");
                return;
            }
            
            try {
                int buyAmount = Integer.parseInt(numberStr);
                if (buyAmount <= 0) {
                    appendLog("System: Invalid input! Purchase quantity must be greater than 0!");
                    return;
                }

                Object[] payloadData = new Object[]{currentProduct, buyAmount};
                Message msg = new Message(MessageType.PURCHASE_REQ, txtUsername.getText(), payloadData);
                sendMessage(msg);
                appendLog("Client: Sending purchase request for " + productId + " | Qty: " + buyAmount + " (Version: v" + currentProduct.getVersion() + ")");
            } catch (NumberFormatException ex) {
                appendLog("System: Quantity must be an integer!");
            }
        });
    }

    private void connectToServer() {
        try {
            String ip = txtServerAddress.getText().trim();
            int port = Integer.parseInt(txtPort.getText().trim());
            
            appendLog("Connecting to server " + ip + ":" + port + "...");
            socket = new Socket(ip, port);
            
            out = new ObjectOutputStream(socket.getOutputStream());
            in = new ObjectInputStream(socket.getInputStream());
            isConnected = true;
            
            btnLogin.setEnabled(false);
            txtUsername.setEditable(false);
            btnLogout.setEnabled(true);
            btnStockCheck.setEnabled(true);
            btnOrder.setEnabled(true);
            appendLog("System: Connection successful! Logged in as: " + txtUsername.getText());

            new Thread(this::listenForServerMessages).start();
            
        } catch (Exception ex) {
            appendLog("Connection failed: " + ex.getMessage());
            appendLog("Please ensure the Server is running.");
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
            currentProduct = null; 
            appendLog("System: Disconnected from the server.");
        } catch (Exception ex) {
            appendLog("Error disconnecting: " + ex.getMessage());
        }
    }

    private void sendMessage(Message msg) {
        try {
            out.writeObject(msg);
            out.flush();
        } catch (Exception ex) {
            appendLog("Failed to send message: " + ex.getMessage());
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
                    appendLog("Connection to server unexpectedly lost.");
                    disconnectFromServer();
                });
            }
        }
    }

    private void processServerResponse(Message response) {
        switch (response.getType()) {
            case QUERY_STOCK_RES:
                appendLog("--- Latest Stock Info ---");
                Product p = (Product) response.getPayload();
                currentProduct = p; 
                appendLog(String.format("Product ID: %s | Name: %s | Stock: %d | Version: v%d", 
                        p.getProductId(), p.getProductName(), p.getStockQuantity(), p.getVersion()));
                break;
            case PURCHASE_RES:
                if (response.isSuccess()) {
                    appendLog("✅ Purchase successful! " + response.getPayload().toString());
                    currentProduct = null; 
                } else {
                    appendLog("❌ Purchase failed: " + response.getPayload().toString());
                }
                break;
            case ERROR_RES:
                appendLog("⚠️ Server Error: " + response.getPayload().toString());
                break;
            default:
                appendLog("Received unknown message from server: " + response.getPayload().toString());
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
