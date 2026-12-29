const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read or write any user workspace collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").set({
      userId: ALICE_UID,
      name: "Unauthorized",
      category: "General",
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("Owner profile, project, memory, conversation, and message lifecycle", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 10000);

  // Profile create & partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      lastSyncNote: "Initial sync",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      lastSyncNote: "Synced 2 items",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Project create & query
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_fabric_1").set({
      userId: ALICE_UID,
      name: "Spring Knitwear",
      description: "GSM and supplier costing",
      instructions: "Always include MOQ",
      category: "Fashion",
      colorHex: "#8AB4F8",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("projects").get());

  // Memory create & update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      title: "Preferred GSM",
      content: "Use 280 GSM combed cotton for hoodies.",
      category: "PROJECT",
      classification: "PROJECT_DECISION",
      tagsCsv: "cotton,gsm",
      projectId: "proj_fabric_1",
      sourceLabel: "Manual entry",
      status: "APPROVED",
      version: 1,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("memories").get());

  // Conversation & message create
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").set({
      userId: ALICE_UID,
      title: "Costing Review",
      projectId: "proj_fabric_1",
      modelId: "gemini-4-hydrogen",
      tagsCsv: "costing",
      pinned: true,
      archived: false,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1")
      .collection("messages").doc("msg_1").set({
        userId: ALICE_UID,
        role: "user",
        content: "Calculate unit cost for 500 pieces.",
        modelId: "gemini-4-hydrogen",
        providerName: "Firebase AI Logic",
        createdAt: past,
        updatedAt: past,
      })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1")
      .collection("messages").get()
  );
});

test("Security bounds: reject cross-user access, ghost fields, @DocumentId 'id', future timestamps, and immutable mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").set({
      userId: ALICE_UID,
      name: "Alice Private Project",
      category: "Engineering",
      createdAt: past,
      updatedAt: past,
    })
  );

  // Cross-user read & write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").update({
      name: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field / @DocumentId 'id' injection
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_2").set({
      id: "proj_2",
      userId: ALICE_UID,
      name: "Should fail",
      category: "General",
      createdAt: past,
      updatedAt: past,
    })
  );

  // Reject tampered future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_3").set({
      userId: ALICE_UID,
      name: "Future timestamp",
      category: "General",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: past,
    })
  );

  // Reject immutable createdAt mutation on update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Encrypted vaults: owner create/list/read/rename/delete and security denials", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const sha = "a".repeat(64);
  const aad = "b".repeat(64);

  const validManifest = {
    userId: ALICE_UID,
    label: "Weekly Vector Backup",
    scope: "BOTH",
    cryptoVersion: "ARENACLOUD_AES256GCM_V1",
    kdfIterations: 100000,
    saltBase64: "AAAAAAAAAAAAAAAAAAAAAA==",
    ivBase64: "AAAAAAAAAAAAAAAA",
    ciphertextSha256: sha,
    aadHashHex: aad,
    chunkCount: 1,
    encryptedBytesSize: 256,
    itemCount: 4,
    vectorDim: 128,
    hasVectors: true,
    hasDocumentIndex: true,
    createdAt: past,
    updatedAt: past,
  };

  const validChunk = {
    userId: ALICE_UID,
    chunkIndex: 0,
    dataBase64: "Y2lwaGVydGV4dA==",
    createdAt: past,
  };

  const vaultRef = aliceDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").doc("vault_1");
  const chunkRef = vaultRef.collection("chunks").doc("chunk_0");

  await assertSucceeds(vaultRef.set(validManifest));
  await assertSucceeds(chunkRef.set(validChunk));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").get());
  await assertSucceeds(vaultRef.collection("chunks").get());

  // Owner can rename label only
  await assertSucceeds(
    vaultRef.update({
      label: "Renamed Snapshot",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Manifest crypto metadata is immutable
  await assertFails(
    vaultRef.update({
      ciphertextSha256: "c".repeat(64),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Encrypted chunks are immutable (no update allowed)
  await assertFails(chunkRef.update({ dataBase64: "dGFtcGVyZWQ=" }));

  // Unauthenticated & cross-user access denied
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").doc("vault_1").collection("chunks").doc("chunk_0").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").doc("vault_1").delete());

  // Reject invalid crypto version, future timestamp, and extra ghost fields
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").doc("vault_bad").set({
      ...validManifest,
      cryptoVersion: "PLAINTEXT",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").doc("vault_ghost").set({
      ...validManifest,
      id: "vault_ghost",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("encrypted_vaults").doc("vault_future").set({
      ...validManifest,
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // Owner can delete chunk then manifest
  await assertSucceeds(chunkRef.delete());
  await assertSucceeds(vaultRef.delete());
});

