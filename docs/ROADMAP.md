# InkHeart Roadmap

**What InkHeart is:** a private, secure journal for your phone and laptop. It has carefully designed AI that helps you hear your own voice more clearly, rather than speaking for you. The server can never read what you write.

**What InkHeart is not:** a counsellor, therapist or doctor. It doesn't diagnose or treat anything, and it makes no health claims. How the AI behaves is governed by [AI_PRINCIPLES.md](AI_PRINCIPLES.md).

Milestones are listed in order, and each one builds on the one before it.

---

## v0.2: Hardened core

Make the cryptography fully match the zero-knowledge promise. This work is in the Java backend and CLI.

- [x] **Key hierarchy:**
  - Derive a master key with salted Argon2id.
  - Split it with HKDF into a login key and a key-encryption key.
  - A random **account key** is wrapped by the key-encryption key.
  - Each entry gets its own random **entry key**, wrapped by the account key.

  Result: every guess against the server's stored login data costs a full Argon2 run. The account key makes password change cheap. The entry keys make it possible to share a single page later.
- [x] **Complete SRP:**
  - The client verifies the server's proof (M2), so authentication is mutual.
  - Each login gets a single-use session that expires.
  - The login step doesn't reveal which emails have accounts.
- [x] **Input validation and consistent error handling** across the API.
- [x] **Time capsule, enforced:** locked entries aren't returned before their unlock date. For now the server enforces this; see v0.7 for a cryptographic version.
- [x] **Tags encrypted as one field:** this hides how many tags an entry has and stops anyone from silently reordering or dropping them.
- [x] **CI:** build and test jobs on every pull request.
- [ ] **CodeQL and Dependabot:** automatic code scanning and dependency updates.
- [x] **[`THREAT_MODEL.md`](THREAT_MODEL.md):** what the server can and cannot learn, who the attackers are, and the known limits.
- [ ] **`PROTOCOL.md` with test vectors:** a precise spec of the key hierarchy and the wire protocol, plus fixed inputs and expected outputs. Any client in any language can then prove it's compatible. The Java CLI becomes the reference client.

## v0.3: A backend ready for many devices

- [ ] **PostgreSQL** for persistent storage. H2 stays for tests.
- [ ] **Docker Compose:** `docker compose up` starts the database and the backend.
- [ ] **Sync API:** fetch what changed since your last sync, using a version number on each entry. If the same entry is edited on two devices, keep both copies instead of silently losing one.
- [ ] **Encrypted attachment storage:** photos are stored as encrypted files in S3-compatible storage (MinIO for local development). Each file has its own key, wrapped by its entry's key.
- [ ] **Password change:** re-wraps one key and leaves entries untouched.
- [ ] **Recovery key:** a random key shown once at signup that can unwrap your account key if you forget your password. The service can't read your data, so it can't help you recover it.
- [ ] **Password strength check** at registration. Offline guessing against weak passwords can't be fully prevented, so stop weak passwords at the door.
- [ ] **Export:** decrypt on your own device to Markdown (with photos), or save an encrypted backup file, so your data stays portable.
- [ ] **Architecture diagram** in the README, drawn in Mermaid.

## v0.4: The app, write anywhere

One TypeScript and React codebase, installable on your phone's home screen and on your laptop as a web app (PWA). If iOS limits on web apps get in the way, the same code can later be wrapped for the app stores.

- [ ] **TypeScript crypto core:**
  - It implements `PROTOCOL.md` and passes the same test vectors as the Java client.
  - It uses WebCrypto and vetted libraries, with no hand-written crypto primitives.
- [ ] **Offline-first:** entries are saved encrypted on the device and sync when you're back online. You can write in a cab with no signal.
- [ ] **Home page:** a calm, welcoming place to land, with writing always one tap away. Its design is worked out in `DESIGN.md`.
- [ ] **The page:** a clean, distraction-free writing surface. Drafts are autosaved and encrypted on the device, and phone dictation works.
- [ ] **Photos:**
  - Take a picture where you are, or attach one, and it's compressed and encrypted on the device before upload.
  - The photo's location stays inside the encryption, as a memory for you only.
- [ ] **Paper pages:** photograph a handwritten page and keep it as an entry.
- [ ] **Naming your feelings (optional):**
  - Choose how pleasant and how energetic you feel, then pick precise emotion words. Mixed feelings are allowed.
  - The value is in naming it yourself, so the AI never fills this in.
  - Your choices power filtering, search and your own trend views.
  - This replaces the current free-text mood field.
- [ ] **Remembering:**
  - a timeline, a calendar and "on this day"
  - a "don't bring this back" option on any entry
- [ ] **Privacy you can see:**
  - an "encrypted on this device" indicator
  - a "what the server sees" view that shows the stored ciphertext
  - auto-lock when the app is idle
  - a quick-hide shortcut
- [ ] **Design system, documented in `DESIGN.md`:**
  - a warm "ink and paper" palette and comfortable reading typography
  - a warm dark mode for writing at night
  - WCAG AA contrast and reduced-motion support
- [ ] **Web hardening:**
  - The app's code is hosted separately from the API.
  - Subresource Integrity and a strict Content Security Policy lock down the page.
  - A fingerprint of each release is published.
  - The remaining risk of web delivery is written down in `THREAT_MODEL.md`.
- [ ] **Testing with people:** usability sessions with 3–5 people, plus daily use by the author. Record what you learned and what you changed in `DESIGN.md`.
- [ ] **Demo recording** in the README.

## v0.5: Share a page with the people you choose

Not social media. A page, a memory or a thought, shared with someone you love.

- [ ] **Share one page:** only that page's key is shared, and the rest of the journal stays sealed.
- [ ] **To another InkHeart user:**
  - The page key is encrypted for them alone.
  - The two of you confirm each other's keys once, by scanning a QR code or comparing a short code. This stops the server from quietly substituting a key.
- [ ] **To anyone else:**
  - Send a private link that carries the key in the part of the address after `#`, which browsers never send to the server.
  - Optionally protect it with a passphrase.
  - Links can expire, and you can revoke them.
- [ ] **Letters:** share a page that opens on a chosen date, such as a birthday or an anniversary.
- [ ] **Photos are shared without their location data.**
- [ ] **Honest un-sharing:** before you send, the app explains that revoking a link stops future access but can't undo what someone has already read.
- [ ] **No likes, followers, feeds or counts.**

## v0.6: AI that keeps your voice yours

Every feature follows [AI_PRINCIPLES.md](AI_PRINCIPLES.md).

- AI is off by default, and you turn it on feature by feature.
- Models run on your own devices: capture anywhere, reflect at your desk.

Features are built in order of risk, lowest first.

- [ ] **Transcribe:** turn photographed handwritten pages into text, on the device. Your words, made searchable.
- [ ] **Find:** search by meaning ("times I felt overwhelmed at work").
  - Embeddings are computed on the device.
  - The index is stored locally and encrypted with a key derived from the account key.
  - Embeddings are treated as sensitive data, because research shows text can be reconstructed from them (Morris et al., 2023).
- [ ] **Resurface:** bring back your own past words when they're relevant. For example: "Last time you felt like this, in March, you wrote that walking helped." Every one links to the original entry.
- [ ] **Reflect:**
  - It asks questions, and only about something you've already written.
  - It never advises on decisions.
  - Sessions come to an end instead of running as endless chat.
- [ ] **Describe patterns:** themes you wrote about this month. It describes and never prescribes, and you can correct or dismiss anything.
- [ ] **Care in hard moments:**
  - follows published safe-messaging guidelines
  - points to human help and to people you trust
  - never contacts anyone without your consent
  - reviewed by a mental-health professional before release
- [ ] **Offline test:** CI runs the AI features with all networking except loopback disabled, proving that nothing leaves the machine.
- [ ] **`EVAL.md`:** measures both quality and principles.
  - retrieval and answer quality on a synthetic journal dataset (no real people's data)
  - a test set, including synthetic entries written in vulnerable moments, checking that the AI never advises, diagnoses, writes in your voice or simply agrees with you
  - user studies on whether reflection still feels like your own

## v0.7: Zero-trust extras (optional)

Protect against a server that actively misbehaves, not just one that's curious.

- [ ] **Malicious-server test suite:** a fake backend that tampers with, swaps, replays and rolls back data. The tests prove the client detects each attack it claims to.
- [ ] **Rollback and deletion detection:** version numbers in each entry's AAD, plus an authenticated index of entries, so the server can't silently serve old versions or drop entries.
- [ ] **Length padding:** pad ciphertext to fixed size buckets so its length doesn't reveal how long an entry is.
- [ ] **Cryptographic time capsule:** timelock encryption using the drand network, so an entry or letter can't be opened before its date, not even by the server.

---

## Not planned (and why)

- **Social features** (public posts, feeds, likes, followers). InkHeart is for private reflection and close connection, not for performing for an audience.
- **AI that writes for you, decides for you, diagnoses you, or poses as a companion.** See [AI_PRINCIPLES.md](AI_PRINCIPLES.md).
- **Cloud AI on user data.** It contradicts the core promise. Cloud models appear only in the evaluation, and only on synthetic data.
- **Medical or therapeutic claims.** InkHeart is a journal, not a treatment.
