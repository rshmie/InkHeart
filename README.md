# 🌿 InkHeart 🖋️

Your private journal, encrypted on your device and unreadable by anyone but you.

InkHeart is a journaling application built for those who value privacy. It uses a zero-knowledge architecture: your entries are encrypted on your device *before* they're sent to the backend, and your password never leaves your device at all.
The server stores only ciphertext and never holds a key that can decrypt it, so even the people running the service can't read your entries. [THREAT_MODEL.md](docs/THREAT_MODEL.md) spells out exactly what the server can and can't learn.

> ### 📍 Current State: Architectural Demo
>
> This project is a fully functional proof-of-concept demonstrating the zero-knowledge architecture and end-to-end encryption. The backend currently uses an **in-memory H2 database**, meaning **all data will be cleared when the server is shut down**.
>
> Persistent storage is my high-priority item on the project [Roadmap](#roadmap).
>

## Why InkHeart?

Most journaling apps today rely on centralized cloud storage, leaving your personal data vulnerable to breaches, misuse and legal obligations. InkHeart is built for users who demand complete control over their data and privacy.

It's ideal for:
-   Personal journaling with absolute privacy.
-   Secure note-taking (e.g., for therapy notes, health records, or private reflections).
-   Developers looking to dive deep into zero-knowledge systems or implement strong cryptographic practices.

By using the zero-knowledge principle with end-to-end encryption and client-side authentication, InkHeart ensures that **only you** can read your entries. Not even the system administrators can, provided your password is strong. The server does still see some metadata, such as when entries were written; see the [threat model](docs/THREAT_MODEL.md).

## Tech Stack

* **Language:** Java 17
* **Framework:** Spring Boot 3
* **Database:** H2 (In-Memory Mode)
* **Security:** Spring Security
    * **Cryptographic Primitives:** Bouncy Castle
    * **SRP6a Implementation:** NimbusDS
* **Build Tool:** Maven
* **Key Protocols:** SRP-6a, Argon2id, HKDF-SHA256, AES-256-GCM

## The Core Principle: Zero Knowledge

In a world where data is a commodity, InkHeart gives you a private space that's truly yours. It leverages **zero-knowledge architecture**, a paradigm where 
the server cannot access user data even if it wants to. This is not merely an implementation detail but a fundamental architectural principle.

**What Zero-Knowledge Means in Practice**:

The term "zero-knowledge" originates from cryptographic proof systems where one party (the prover) can prove to another party (the verifier) that they 
know a value without revealing the value itself. InkHeart extends this concept to data storage and authentication:

1. **Data Encryption Without Server Keys**: All journal entries are encrypted on the client device before transmission. Your password is turned into keys on your device
  using a memory-hard key derivation function (Argon2id). Each entry is encrypted with its own random key, and those keys travel and are stored only in wrapped (encrypted) form.
  The keys that can unwrap them never leave your device. The server receives only ciphertext, which can't be decrypted without your password.

2. **Authentication Without Password Transmission**: Traditional authentication systems require users to send their password to the server, which then 
 verifies it against a stored hash. This creates a window of vulnerability where the server sees the plaintext or hashed password. InkHeart uses the Secure Remote Password (SRP) protocol, 
 a Password-Authenticated Key Exchange (PAKE) mechanism that allows the server to verify the user without the password ever leaving the client device. The server proves itself to the client in return,
 so authentication works in both directions.

3. **Irrecoverable by Design**: If a user forgets their password, their data cannot be recovered. This is not a limitation but a feature that proves the 
 zero-knowledge guarantee. If data were recoverable, it would mean the service provider retained some mechanism to decrypt user data, violating the zero-knowledge 
 principle. This trade-off explicitly prioritizes privacy over convenience. (A planned recovery key keeps this property: you hold it, not the server.)

## Features

* 🔐 **Secure User Registration & Login:** Authentication powered by the Secure Remote Password (SRP) protocol.
* ✍️ **Full CRUD Operations:** Create, view, edit, and delete journal entries.
* 🏷️ **Mood and Tags:** Tag each entry with a mood and tags for easy reflection. Tags are encrypted together, so the server can't even count them.
* ⏳ **Time Capsule:** Lock an entry until a future date. It stays hidden until then.
* 🔍 **Powerful Search:** Filter entries by date range, view the 10 most recent entries, and search by mood, tag, or keyword/phrase.
* 🔒 **End-to-End Encrypted:** All features operate on data that is only ever decrypted on the client side.

## Security Design Deep Dive

This project was built with a security-first mindset using modern, peer-reviewed cryptography. The full analysis, including what remains unprotected, is in [THREAT_MODEL.md](docs/THREAT_MODEL.md).

### The key hierarchy

```
password + salt ──Argon2id──▶ master key ──HKDF──┬─▶ auth key ─────▶ SRP (proves who you are)
                                                 └─▶ key-encryption key
                                                         │ wraps
                               random account key ◀──────┘
                                       │ wraps (one per entry)
                               random entry key ──▶ encrypts that entry
```

* Only the Argon2id step is slow, and every path from the server's data back to your password goes through it.
* Changing your password will only need one key re-wrapped, not every entry re-encrypted.
* Because each entry has its own key, a single page can later be shared without exposing the rest of the journal.

### 1. Key Derivation: Argon2id + HKDF
Your password and a random per-account salt go through Argon2id, a memory-hard function designed to resist GPU- and ASIC-based cracking. HKDF-SHA256 then splits the result into two independent keys: one for logging in, and one for unwrapping your account key.

* **The salt matters:** two people with the same password get completely unrelated keys, and an attacker can't precompute one list of guesses that works against every account.
* **Current parameters** exceed OWASP's minimum for Argon2id and are close to RFC 9106's 64 MiB profile. Each account stores the settings it was created with, so they can be raised later without locking anyone out. The client refuses weaker settings, even if a server sends them.
    ```java
    ARGON2_ITERATIONS = 3;
    ARGON2_MEMORY_KIB = 65536; // 64 MiB: memory-hard, deters GPU-based attacks
    ARGON2_PARALLELISM = 1;    // maintains cross-platform compatibility
    ```

### 2. Authentication: Secure Remote Password (SRP-6a)
SRP is a Password-Authenticated Key Exchange (PAKE) protocol.

* **Why SRP?** The server can check that you know your password without the password, or anything that could be replayed, ever crossing the network. An eavesdropper learns nothing useful.
* **What SRP doesn't do on its own:** someone who steals the server's stored verifier can still guess passwords offline. InkHeart builds the verifier from the Argon2id-derived auth key, not the raw password, so every guess costs a full Argon2id run.
* **Mutual authentication:** the client checks the server's proof (M2) before trusting the login, so an impostor server is rejected.
* **Hardened login flow:** each login attempt gets its own single-use session that expires after 60 seconds, and the login step doesn't reveal which emails have accounts.

### 3. Encryption: AES-256-GCM
Journal entries and their metadata are encrypted using AES-256-GCM, an Authenticated Encryption with Associated Data (AEAD) cipher.

* **Why AES-256-GCM?** It provides confidentiality (your data is secret), integrity, and authenticity (your data can't be tampered with unnoticed). It is fast and widely used in secure applications. A fresh random 96-bit (12-byte) IV is generated for every encryption, which is a critical requirement for AES-GCM's security.
* **AAD**: GCM takes optional extra data that isn't secret but is bound to the ciphertext. InkHeart uses it so ciphertext can't be moved to a context it doesn't belong to:
    * Entry fields use `AAD = concatenate(Entry_ID, Field_Name)` (separated by ":"). Content swapped between fields, or between entries, fails to decrypt.
    * Wrapped keys carry their purpose, and for entry keys their entry ID, so the server can't swap one entry's key for another's.

## Getting Started

**Prerequisites:**
* JDK 17 or higher
* Git
* Maven (optional, as the Maven wrapper is included)

**Installation & Build:**
1.  Clone the repository: (or download the zip)
    ```sh
    git clone https://github.com/rshmie/InkHeart.git
    ```
2.  Navigate to the project directory:
    * If you cloned the repo:
      ```sh
       cd InkHeart
      ```
      
    * If you downloaded the ZIP and extracted it:
      ```sh
       cd InkHeart-main
      ```
    Make sure you're in the root directory before building or running the project/script.

**Build and Run (Automated):**

A convenient helper script is provided to automate the entire build and launch process.

1. Start the Application:
   Run the starter script from the project root
   ```sh
      ./start-inkHeart.sh
   ```
   This script will perform the following actions:
   - Build the entire project.
   - Start the Spring Boot backend server in the background.
   - Launch the interactive Command-Line Interface (CLI) where you can register a new account or log in.
   - Prompt you to shut down the backend server after your CLI session ends.

    <br/>To run only the CLI (assuming the backend is already running):
    ``` sh
       ./start-inkHeart.sh --only-cli
    ```
      

2. Stopping the Server:
   If you need to manually stop the backend server, use the provided script:
   ```sh
      ./stop-backend.sh
   ```

*Note: These scripts assume a Unix-like shell (macOS/Linux/Git Bash on Windows).
If you're on Windows and using CMD or PowerShell, consider using WSL or Git Bash.*

**Optional: Manual Build and Run**

If you prefer to run the components separately, you can do so from the project's root directory.

1.  **Build the Project:**
    First, build both the backend and CLI modules.
    ```sh
    ./mvnw clean install
    ```
    This command compiles the source code, runs tests, and packages the application into executable JAR files.

    <br/>**JWT Secret Handling**:
    During the build process, a `jwt.properties` file is automatically generated under the `inkHeart-backend` directory if one does not already exist.
    This file contains a secure JWT secret and is used internally by the backend for authentication.
    To enhance security, this file is explicitly excluded from version control (via `.gitignore`), eliminating the need for manual secret configuration, especially in environments without a dedicated secret manager.


2.  **Run the Application (in separate terminals):**
    You will need two separate terminal windows, both at the project's root.

    * **Terminal 1: Start the Backend Server**
      Run the following command to start the server. It will launch on port 8080 by default.
        ```sh
        java -jar inkHeart-backend/target/inkHeart-backend-*.jar \
          --spring.config.additional-location=file:inkHeart-backend/jwt.properties
        ```
        The extra option points the backend at the generated JWT secret. Without it, startup fails with `Could not resolve placeholder 'jwt.secret'`.

    * **Terminal 2: Run the CLI Client**
      In your second terminal, run this command to start the interactive command-line interface.
        ```sh
        java -jar inkHeart-cli/target/inkHeart-cli.jar
        ```


## Roadmap

The full plan, with the reasoning behind each item, is in [ROADMAP.md](docs/ROADMAP.md).

- **v0.2 Hardened core:** a salted Argon2id → HKDF key hierarchy with an account key and per-entry keys, SRP with mutual authentication, a threat model, and a protocol spec with test vectors.
- **v0.3 Backend for many devices:** PostgreSQL, Docker Compose, sync, encrypted photo storage, password change, a recovery key and export.
- **v0.4 The app:** an installable web app for phone and laptop that works offline. It offers a clean page, photos, optional feelings check-ins, a way to look back on memories, and privacy you can see.
- **v0.5 Sharing:** share a single page or a dated letter with the people you choose. No feeds, no likes.
- **v0.6 AI that keeps your voice yours:** on-device transcription, search and reflection, governed by [AI_PRINCIPLES.md](docs/AI_PRINCIPLES.md).
- **v0.7 Zero-trust extras:** malicious-server tests, rollback detection, length padding and a cryptographic time capsule.

InkHeart is a journal, not a counsellor, therapist or doctor. It doesn't diagnose or treat anything.

## License

InkHeart is released under the [MIT License](LICENSE).
