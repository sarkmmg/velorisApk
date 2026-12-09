# S3XY Drive — Firestore Security Specification (Phase 0)

## 1. Data Invariants
1. **Strict Ownership & PII Isolation**: `/users/{userId}` contains user PII (`email`, `displayName`) and personal vehicle quick-controls configuration (`quickControlsOrder`, `serverBaseUrl`, `pairedCode`). Only the authenticated, email-verified owner (`request.auth.uid == userId && request.auth.token.email_verified == true`) may `get`, `create`, `update`, or `delete` their own document. Blanket `list` queries on `/users` are strictly denied (`allow list: if false`).
2. **Identity & Temporal Integrity**: `uid` MUST match `userId` and `request.auth.uid` on create and remain immutable on update. `createdAt` MUST equal `request.time` on create and remain immutable on update. `updatedAt` MUST equal `request.time` on both create and update.
3. **Total Array Guarding**: `quickControlsOrder` MUST be a list of length 5..16 whose elements are strictly constrained via `.hasOnly([...])` to valid S3XY Drive command IDs.
4. **No Shadow Fields**: Both `create` (`hasAll` + `hasOnly`) and `update` (`affectedKeys().hasOnly(...)`) reject any unallowed keys (such as `isAdmin`, `role`, or arbitrary ghost fields).
5. **Path Variable Hardening**: `{userId}` MUST satisfy `isValidId(userId)` (`<= 128` chars, `^[a-zA-Z0-9_\-]+$`).

## 2. The "Dirty Dozen" Adversarial Payloads (Must All Return PERMISSION_DENIED)
1. **Unauthenticated Read**: `GET /users/user_1` with `auth = null`.
2. **Cross-User PII Read**: `GET /users/user_2` authenticated as `user_1`.
3. **Collection Scraping List**: `LIST /users` authenticated as `user_1`.
4. **Unverified Email Write**: `CREATE /users/user_1` with `email_verified = false`.
5. **Identity Spoofing**: `CREATE /users/user_1` with `uid: "user_2"`.
6. **Shadow / Ghost Field Injection (Create)**: `CREATE /users/user_1` with extra key `isAdmin: true`.
7. **Shadow / Ghost Field Injection (Update)**: `UPDATE /users/user_1` adding `role: "superadmin"`.
8. **Invalid Command ID Poisoning**: `UPDATE /users/user_1` with `quickControlsOrder: ["doors", "climate", "windows", "hazards", "INJECTED_XSS"]`.
9. **Array Overflow / DoW**: `UPDATE /users/user_1` with `quickControlsOrder` containing 25 elements (> 16).
10. **Malicious Server URL Scheme**: `UPDATE /users/user_1` with `serverBaseUrl: "javascript:alert(1)"`.
11. **Immutable Field Tampering**: `UPDATE /users/user_1` modifying `createdAt` or `uid`.
12. **Client-Spoofed Timestamp**: `CREATE /users/user_1` with client timestamp instead of `request.time`.
