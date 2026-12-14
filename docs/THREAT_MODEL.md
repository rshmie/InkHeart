# InkHeart Threat Model

This page covers what InkHeart protects, who it protects against, what the server can and cannot learn, and the limits that remain. It describes the code as it is today (the Java backend and CLI), not the roadmap.

---

## Assets

- **Journal content:** titles, entry text, mood and tags.
- **The password**, and the keys derived from it.
- **Whether someone has an account at all.** For a private journal, that is sensitive in itself.

## Adversaries

| Adversary | Can do | Main defence |
|---|---|---|
| **Curious server operator** | Read everything the server stores and logs | Content is encrypted on the client; the server never holds a key that can decrypt it |
| **Attacker with a database dump** | Guess passwords offline against the stored data | Every guess costs a full Argon2id run (64 MiB, 3 passes) |
| **Network eavesdropper** | Watch traffic between client and server | SRP never sends the password, and content is already encrypted. Without TLS, though, the session token is exposed (see [Known limitations](#known-limitations)) |
| **Impostor server** (wrong URL, hijacked DNS) | Pretend to be InkHeart without holding your verifier | The client checks the server's SRP proof (M2) before trusting anything |
| **Man in the middle** relaying to the real server | Pass messages along, reading and changing them | Can't learn the password or any key. Without TLS, though, it can steal the session token. M2 doesn't help here, because the real server computes it |
| **Account prober** | Ask the login endpoint about many emails | Unknown emails get a challenge that looks real and fails like a wrong password. Registration still reveals existing emails |
| **Malicious server** (actively lies) | Delete, withhold, or roll back stored data | **Only partly covered.** See [Known limitations](#known-limitations) |

---

## Key hierarchy

```
password + kdfSalt
      │  Argon2id (64 MiB, t=3, p=1)       ← the only slow step; every attack must pay it
      ▼
  masterKey  (client memory only, never sent, never stored)
      ├── HKDF "InkHeart v1 auth" ──▶ authKey ──▶ SRP verifier          (stored on the server)
      └── HKDF "InkHeart v1 kek"  ──▶ kek
                                       │ AES-256-GCM wrap
  accountKey  (random) ────────────────┴──────▶ wrappedAccountKey  (stored on the server)
      │ AES-256-GCM wrap, AAD = entry ID
      ▼
  entryKey  (random, one per entry) ──────────▶ wrappedEntryKey    (stored with the entry)
      │
      ▼
  encrypts that entry's fields (AES-256-GCM, AAD = entry ID + field name)
```

---

## What the server can never see

- The password, the master key, the auth key or the key-encryption key
- The account key or any entry key (it only stores them wrapped)
- Titles, entry text, mood and tags (all encrypted with AES-256-GCM)

## What the server can see (metadata)

- The email address of each account
- For each entry: when it was created and last edited, and its time-capsule date (`visibleAfter`), all in plaintext
- How many entries each account has
- The approximate length of every title and entry text, because AES-GCM doesn't hide length
- Whether an entry has a mood and whether it has tags (the tags themselves are encrypted together, so their number is hidden)
- Each account's Argon2id settings, and its salts
- It can also observe, and could log, login times, IP addresses, and which entries are opened, edited or deleted

---

## Protections in place

- **Salted Argon2id** with settings stored per account. Two users with the same password get unrelated keys.
- **SRP-6a fed from an Argon2-derived key**, not from the password. Guessing against a stolen verifier costs a full Argon2id run per guess.
- **Mutual authentication.** The client checks the server's proof (M2) before it uses the session token or unwraps any key. This stops a fake server that doesn't hold your verifier. It doesn't stop a man in the middle who relays to the real server; that needs TLS.
- **Downgrade protection.** The client refuses Argon2id settings weaker than its defaults, or large enough to hang it, even if the server sends them.
- **Random keys wrapped in layers.** Entries are never encrypted directly with a password-derived key. The AAD binds each wrapped key to its purpose and to its entry, so the server can't swap keys between entries.
- **Field-level AAD.** A ciphertext can't be moved to another field or another entry without decryption failing.
- **Single-use login sessions.** Each SRP challenge gets a random ID, works for one attempt only, and expires after 60 seconds.
- **No account enumeration at login.** Challenges for unknown emails use salts derived from a server secret, so they stay the same on every request, and they fail exactly like a wrong password.
- **Password handling.** The client keeps the password as a `char[]` and wipes it after deriving the keys.

---

## Known limitations

These are known, and accepted for now. Most have a planned fix in the [roadmap](ROADMAP.md).

- **Weak passwords can still be guessed offline.** With a database dump, an attacker can try passwords at Argon2id cost. A strong password defeats this; a weak one won't. *(Planned: a password-strength check at registration.)*
- **No rate limiting on login.** Nothing limits how many login attempts someone makes. Each guess still costs the attacker a full Argon2id run, but there's no throttling or lockout.
- **A malicious server can delete or withhold entries, or serve an older version of an edited entry.** The client doesn't detect it: the AAD has no version number, and there's no authenticated list of entries. *(Planned: v0.7, rollback and deletion detection.)*
- **Transport is plain HTTP on localhost.** A real deployment needs TLS. Without it, an eavesdropper or a man in the middle can steal the session token, and with it read ciphertext and delete entries, though not decrypt them.
- **Session tokens can't be revoked.** A JWT stays valid until it expires after one hour, and there is no server-side logout.
- **`/register` reveals existing emails** by answering 409 for an email already in use. Hiding this needs an email-verification flow.
- **Timing differences** between real and mock login challenges haven't been measured.
- **The time capsule is enforced by the server, not by cryptography.** The server could release a locked entry early. *(Planned: v0.7, timelock encryption.)*
- **Some secrets can't be wiped from memory.** The SRP library takes the auth key as a Java `String`, and `SecretKeySpec` keeps its own copy of each key. Neither can be reliably cleared.
- **AES-GCM uses random 96-bit IVs.** That is safe up to about 2³² encryptions per key, and per-entry keys keep every key far below this limit.

## Out of scope

- **A compromised client device.** Malware on your own computer can read whatever you can.
- **Physical coercion**, or someone watching your screen.
- **Recovery after a forgotten password.** The server holds nothing that can decrypt your journal, so it can't help. *(Planned: a user-held recovery key, which keeps this property.)*

## A note on future clients

A web app served by the backend would weaken these guarantees. Whoever controls the server could quietly ship modified JavaScript that leaks the key. The planned web app (v0.4) will reduce this risk: its code will be hosted separately from the API, locked with Subresource Integrity and a strict Content Security Policy, published with release fingerprints, and installable. The remaining risk will be documented here when it ships.
