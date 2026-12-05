const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_nexus_123";
const BOB_UID = "bob_nexus_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

test("Unauthenticated user cannot read or write any user profile, thread, project, or alert", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      twoFactorEnabled: false,
      biometricLockEnabled: false,
      e2eeEnabled: true,
      themeMode: "DARK",
      fontScale: 1.0,
      pushAlertsEnabled: true,
      highContrastMode: true,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("threads").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("projects").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("alerts").get()
  );
});

test("Owner can create and partially update UserProfile; cross-user and ghost-field writes fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Dev",
      email: "alice@example.com",
      twoFactorEnabled: false,
      biometricLockEnabled: true,
      e2eeEnabled: true,
      e2eeSalt: "c2FsdA==",
      e2eeVerifier: "enc:v1:iv:cipher",
      themeMode: "DARK",
      fontScale: 1.0,
      pushAlertsEnabled: true,
      highContrastMode: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      twoFactorEnabled: true,
      totpSecretCiphertext: "enc:v1:totp",
      fontScale: 1.25,
      geminiApiKey: "AIzaSyGeminiExampleKey123",
      aiStudioApiKey: "AIzaSyAiStudioExampleKey456",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Oversized API key rejected (>300 chars)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      aiStudioApiKey: "x".repeat(301),
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Ghost field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Immutable createdAt mutation rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot read or write Alice's profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  // No listing /users
  await assertFails(aliceDb.collection("users").get());
});

test("Owner can create, update, list threads and create messages; Parent Gate enforced on messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Parent thread missing -> message creation fails
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("threads")
      .doc("thread_missing")
      .collection("messages")
      .doc("msg_1")
      .set({
        userId: ALICE_UID,
        threadId: "thread_missing",
        role: "USER",
        encryptedContent: "enc:v1:abc",
        e2eeProtected: true,
        createdAt: created,
      })
  );

  // Create thread (no @DocumentId `id` field)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("threads")
      .doc("thread_1")
      .set({
        userId: ALICE_UID,
        title: "enc:v1:title",
        mode: "DATA",
        modelName: "gemini-3.8-flash",
        encryptedPreview: "enc:v1:preview",
        e2eeProtected: true,
        messageCount: 1,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Extra `id` field rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("threads")
      .doc("thread_bad_id")
      .set({
        id: "thread_bad_id",
        userId: ALICE_UID,
        title: "Bad",
        mode: "RESEARCH",
        modelName: "gemini-3.8-flash",
        e2eeProtected: false,
        messageCount: 0,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Create message under existing thread
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("threads")
      .doc("thread_1")
      .collection("messages")
      .doc("msg_1")
      .set({
        userId: ALICE_UID,
        threadId: "thread_1",
        role: "ASSISTANT",
        encryptedContent: "enc:v1:answer",
        encryptedMetricsJson: "enc:v1:metrics",
        attachmentNames: ["metrics.csv"],
        modelUsed: "gemini-3.8-flash",
        e2eeProtected: true,
        createdAt: new Date(Date.now() - 2000),
      })
  );

  // List queries succeed for owner, fail for Bob
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("threads")
      .orderBy("updatedAt", "desc")
      .get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("threads")
      .doc("thread_1")
      .collection("messages")
      .orderBy("createdAt", "asc")
      .get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("threads").get()
  );
});

test("Code projects, version control revisions, and system alerts enforce schema and isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .set({
        userId: ALICE_UID,
        name: "Analytics Dashboard",
        language: "html",
        encryptedCode: "enc:v1:htmlcode",
        e2eeProtected: true,
        currentVersion: 1,
        githubRepo: "alice/analytics-dashboard",
        vercelProjectName: "analytics-dash",
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .collection("revisions")
      .doc("rev_1")
      .set({
        userId: ALICE_UID,
        projectId: "proj_1",
        versionNumber: 1,
        versionTag: "v1.0.0",
        commitMessage: "Initial AI code generation",
        encryptedCode: "enc:v1:htmlcode",
        e2eeProtected: true,
        createdAt: new Date(Date.now() - 3000),
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("projects")
      .doc("proj_1")
      .update({
        currentVersion: 2,
        vercelDeployUrl: "https://analytics-dash.vercel.app",
        updatedAt: new Date(Date.now() - 1000),
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("alerts")
      .doc("alert_1")
      .set({
        userId: ALICE_UID,
        category: "VERCEL",
        severity: "SUCCESS",
        title: "Production Deployment Live",
        encryptedMessage: "enc:v1:deployed",
        externalUrl: "https://analytics-dash.vercel.app",
        acknowledged: false,
        createdAt: new Date(Date.now() - 1000),
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("alerts")
      .doc("alert_1")
      .update({
        acknowledged: true,
      })
  );

  // Tampered future timestamp rejected
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("alerts")
      .doc("alert_future")
      .set({
        userId: ALICE_UID,
        category: "SECURITY",
        severity: "CRITICAL",
        title: "Future spoof",
        encryptedMessage: "enc:v1:spoof",
        acknowledged: false,
        createdAt: new Date(Date.now() + 60000),
      })
  );

  // Cross-user alert access rejected
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("alerts").get()
  );
});
