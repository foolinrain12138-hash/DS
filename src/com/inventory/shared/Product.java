package com.inventory.shared;

import java.io.Serializable;

public class Product implements Serializable {
    private static final long serialVersionUID = 1L;
    
    private String productId;
    private String productName;
    private int stockQuantity;
    private double price;
    
    // 分布式锁与并发控制的核心字段
    private int version; 
    private boolean isLocked; 
    private String lockedByClientId; 

    public Product(String productId, String productName, int stockQuantity, double price) {
        this.productId = productId;
        this.productName = productName;
        this.stockQuantity = stockQuantity;
        this.price = price;
        this.version = 1;
        this.isLocked = false;
        this.lockedByClientId = null;
    }
    
    // 基础的 Getters and Setters
    public String getProductId() { return productId; }
    public String getProductName() { return productName; }
    public int getStockQuantity() { return stockQuantity; }
    public void setStockQuantity(int stockQuantity) { this.stockQuantity = stockQuantity; }
    public double getPrice() { return price; }
    
    // 分布式并发与锁机制的控制方法
    public int getVersion() { return version; }
    public void incrementVersion() { this.version++; }
    public boolean isLocked() { return isLocked; }
    public void setLocked(boolean locked) { this.isLocked = locked; }
    public String getLockedByClientId() { return lockedByClientId; }
    public void setLockedByClientId(String lockedByClientId) { this.lockedByClientId = lockedByClientId; }
}