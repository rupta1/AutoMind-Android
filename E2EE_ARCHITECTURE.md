# ThiefTether End-to-End Encryption Architecture

Status: design baseline; implementation is not complete.

## 1. Security objective

Sensitive user-generated and device-security data must be encrypted on the originating Android device before it is persisted remotely. Firebase and other infrastructure providers must receive ciphertext, not application plaintext, for data covered by the E2EE guarantee.

This design does not claim that all account metadata can be hidden from Firebase Authentication. Email/password authentication exposes the account email to Firebase Authentication. That limitation must be disclosed unless the authentication architecture is replaced.

## 2. Trust boundaries and threat model

### Protected against
- A database-only compromise or an unauthorised database reader obtaining plaintext protected records.
- Network observers reading protected payloads in transit.
- Modification, substitution or truncation of authenticated encrypted records, when envelope validation and associated data are checked.
- A revoked device receiving future key material, provided key rotation is completed and the revoked device cannot access a later key version.

### Not automatically protected against
- Malware, root compromise or physical compromise of an unlocked authorised device.
- Screenshots, accessibility abuse, keyboard compromise or plaintext intentionally shown to the user.
- Firebase Authentication observing account email and authentication events.
- Traffic analysis and unavoidable operational metadata such as request timing, approximate record sizes and account/device document paths.
- Previously downloaded plaintext or old keys on a device before revocation.
- Loss of all authorised devices and recovery material.

## 3. Key hierarchy

1. Each account has a random 256-bit account data-encryption key (DEK) for a specific key version.
2. Each device creates its own asymmetric key pair inside Android Keystore. Private keys are non-exportable. Public keys may be published.
3. The account DEK is wrapped separately for each approved device using a reviewed, standardised key-establishment and key-wrapping construction. The server stores only the wrapped DEK and public device metadata.
4. A device unwraps its copy locally and uses the DEK only in memory to encrypt/decrypt account payloads.
5. Each encrypted record uses authenticated encryption (AES-256-GCM or an equivalent reviewed AEAD construction), a fresh unique nonce, and context-bound associated data.

Do not implement a bespoke ECDH/HKDF protocol from scratch. Before implementation, select and pin a maintained, reviewed cryptographic library/protocol with documented Android support, or use a standards-based platform construction whose interoperability and security properties are independently established. Confirm provider/API support on the minimum supported Android API (26) and current devices.

## 4. Device enrolment

- A new device generates its key pair locally and submits only its public key and a non-sensitive protocol/key-version descriptor.
- The new device remains pending and cannot decrypt account data.
- An already trusted device verifies and approves the new device through an authenticated approval flow. The approval must bind the account, new device identity, public-key fingerprint, protocol version and expiry.
- The approving device wraps the current DEK for the new device and uploads the wrapped key record.
- If no trusted device is available, enrolment requires a user-held recovery secret or recovery key. Email/password sign-in alone must not silently grant decryption access.
- Server-side state transitions must prevent an unapproved device from writing itself as trusted.

## 5. Encrypted record envelope

All protected remote records use a versioned envelope with fields conceptually equivalent to:

- schemaVersion
- cryptoVersion
- algorithm
- keyId
- nonce
- ciphertext
- optional createdAt only where server-side operational timestamps are necessary

Associated data must bind at minimum:
- account scope / owner identifier
- collection and record type
- record identifier
- schema version
- cryptographic key version

The server must not accept a caller-supplied owner scope that differs from the authenticated UID. Associated data must be constructed canonically and identically on encryption and decryption. Never place plaintext sensitive fields alongside the ciphertext.

## 6. Firebase data model and migration

Proposed paths (final schema subject to implementation review):

- users/{uid}/crypto/devices/{deviceId}: public key, key algorithm/protocol version, status, created/approved/revoked timestamps and key fingerprint. No private key.
- users/{uid}/crypto/wrappedKeys/{keyId_deviceId}: encrypted DEK wrapper, wrapper version, recipient device ID, key ID and non-sensitive timestamps.
- users/{uid}/encryptedRecords/{recordId}: encrypted envelope and only minimal routing metadata required by Firestore rules.

The current users/{uid}/devices/{deviceId} records contain plaintext device ID, platform, app version, SDK level and timestamps. They are not retroactively encrypted by this design. Before migration, inventory all readers/writers and design a versioned transition. Do not break device registration or existing account screens by switching schemas without updating every caller and rule.

Firebase Auth email remains visible to Firebase. Do not claim strict encryption of all information while this is true.

## 7. Recovery, rotation and revocation

- Generate recovery material on-device with sufficient entropy; show it once and require explicit user confirmation that it has been saved.
- Never send recovery secrets to Firebase or log them.
- Recovery must be tested before enabling it for production accounts.
- Key rotation creates a new DEK version, wraps it for every approved device, and re-encrypts or safely rewraps existing data according to the selected protocol.
- Revocation removes a device from future key distribution and rotates the DEK. Revocation cannot erase keys or plaintext already copied by that device.
- A lost device must be revocable from another trusted device or via the verified recovery flow.

## 8. Local storage and plaintext handling

- Keep device private keys in Android Keystore.
- Protect any local cached sensitive payload using an Android Keystore-backed key; do not assume the existing LocalVaultCrypto key is a shared account DEK.
- Avoid sensitive content in logs, analytics, crash reports, notifications, intents, clipboard, backups and debug UI.
- Define Android backup exclusions and ensure keys/ciphertext cannot be restored into an unusable or unsafe mixed state.
- Clear in-memory DEK references on sign-out and account switch where practical.
- Never persist passwords, raw DEKs, private keys or recovery secrets in SharedPreferences, Firestore or files.

## 9. Firestore rules and server responsibilities

- Default deny.
- Enforce authenticated owner scope on every account path.
- Validate exact allowed envelope fields, field types, size limits, version and immutable ownership fields.
- Restrict device status changes and approval transitions; clients must not self-approve.
- Ensure wrapped key records are readable only by the owner account's authenticated clients, while recognising that Firestore rules cannot prove a client has actually decrypted or securely stored a key.
- App Check is defence-in-depth, not an E2EE mechanism.
- Rules must be deployed and tested separately; committing rules does not deploy them.

## 10. Verification and acceptance criteria

### Cryptographic tests
- Correct round-trip for each supported format and key version.
- Reject modified ciphertext, nonce, tag, associated data, owner scope, record ID and schema version.
- Reject wrong keys, unsupported algorithms and unsupported versions.
- Verify nonce uniqueness under repeated encryption.
- Verify envelope size and malformed-input limits.
- Verify wrapped-key recipient binding and approval binding.

### Data-flow tests
- Inspect Firestore writes and confirm protected payloads contain no plaintext.
- Confirm no plaintext sensitive values leak through logs, crash reports, analytics, notification payloads or backups.
- Confirm cross-account reads/decryption fail.
- Confirm pending/revoked devices cannot obtain new key versions.
- Test recovery, rotation, device loss and sign-out/account-switch flows.
- Test on API 26 and representative current Android devices.

### Release gate
Do not describe ThiefTether as fully end-to-end encrypted until all sensitive data flows are inventoried, migrated, tested and audited, and the Firebase Auth metadata limitation is accurately disclosed or removed by an architecture change.

## 11. Implementation sequence

1. Complete this threat model and select a reviewed Android-compatible key-establishment/key-wrapping implementation.
2. Implement device key identity and public-key registration without changing current device registration behaviour.
3. Implement trusted-device approval and wrapped DEK lifecycle.
4. Implement a canonical encrypted-record repository and Firestore rules.
5. Migrate existing plaintext device metadata with compatibility and rollback planning.
6. Audit all sensitive feature data flows, notifications, logs and backups.
7. Add security tests and verify on emulator and physical devices.
