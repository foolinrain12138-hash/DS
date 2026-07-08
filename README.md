Distributed Inventory Management System

A distributed client-server application developed in Java, featuring concurrent request handling, optimistic locking, and a graphical user interface (GUI).

🚀 Features

Client-Server Architecture: TCP Socket-based communication.

Java Swing GUI: User-friendly interface for login, stock checking, and ordering.

Concurrency Control: Thread pools and priority blocking queues (PriorityBlockingQueue) for server-side task scheduling.

Optimistic Locking: Data versioning mechanism to prevent lost updates in highly concurrent scenarios.

Replication: Basic master-slave data replication mechanism.

🐛 Bug Fixes & Troubleshooting Log

During the development and integration phase, we encountered and successfully resolved several critical issues. Recording them here for future reference:

1. IDE Package Declaration Mismatch

Issue: The declared package "" does not match the expected package "com.inventory..."

Root Cause: The physical folder structure (src/com/...) was created, but the .java files were missing the package declaration at the very first line.

Fix: Added explicit package com.inventory.server; and package.inventory.client; declarations to match the directory tree exactly.

2. The "False Conflict" Optimistic Lock Bug (Serialization Cache)

Issue: After a successful purchase, a subsequent StockCheck returned the old stock and old version number. Trying to purchase again triggered a fake Version conflict! error.

Root Cause: Java's ObjectOutputStream caches previously sent object references to save bandwidth. It was sending a cached version of the Product object instead of the updated state from the server's memory.

Fix: Implemented out.reset(); in ServerMain.java immediately after out.flush(); to forcibly clear the serialization cache, ensuring the client always receives the fresh, updated object.

3. Hardcoded Deduction vs. Dynamic Purchasing

Issue: No matter what quantity was typed in the client GUI, the server always deducted exactly 1 from the inventory.

Root Cause: The initial implementation hardcoded serverProduct.getStockQuantity() - 1 and didn't pass the user's requested quantity in the payload.

Fix: Upgraded the Message payload to an Object[] containing both the Product instance and the buyAmount (integer). The server now dynamically reads this array and deducts the correct amount.

4. The "Negative Quantity" Exploit (Business Logic Flaw)

Issue: Inputting -1 into the purchase amount actually increased the server's stock (acting as a restock rather than a purchase), yet the system displayed "Purchase successful".

Root Cause: Missing validation for negative numbers and zero on both the client and server sides.

Fix: Added buyAmount <= 0 validation checks. The client now blocks the request locally, and the server acts as the ultimate gatekeeper, returning an ERROR_RES for any non-positive purchase attempts.