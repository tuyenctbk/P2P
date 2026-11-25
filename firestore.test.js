const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validCreatePayload(uid, dateIso = "2026-11") {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    dateIso,
    chatUsed: 0,
    audioUsed: 0,
    visionUsed: 0,
    studioUsed: 0,
    bonusGraceCredits: 0,
    graceClaimed: false,
    ecoLiteMode: false,
    fallbackCascadeCount: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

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

test("Unauthenticated user cannot read or write usageQuota", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("monthly").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("usageQuota").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("usageQuota")
      .doc("monthly")
      .set(validCreatePayload(ALICE_UID))
  );
});

test("Owner can create, read, list, update chat/vision usage, toggle Eco Lite, claim +3 grace credits, and monthly rollover reset", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("monthly");

  // Create
  await assertSucceeds(docRef.set(validCreatePayload(ALICE_UID)));

  // Get & List
  await assertSucceeds(docRef.get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("usageQuota").get());

  // Action 1: Record chat & vision usage & fallback cascade
  await assertSucceeds(
    docRef.update({
      chatUsed: 1,
      visionUsed: 2,
      fallbackCascadeCount: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action 2: Toggle Eco Lite Mode
  await assertSucceeds(
    docRef.update({
      ecoLiteMode: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action 3: Claim +3 Grace Credits once
  await assertSucceeds(
    docRef.update({
      bonusGraceCredits: 3,
      graceClaimed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject second grace credit claim in same month
  await assertFails(
    docRef.update({
      bonusGraceCredits: 6,
      graceClaimed: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action 4: New-month rollover reset preserves ecoLiteMode
  await assertSucceeds(
    docRef.update({
      dateIso: "2026-12",
      chatUsed: 0,
      audioUsed: 0,
      visionUsed: 0,
      studioUsed: 0,
      bonusGraceCredits: 0,
      graceClaimed: false,
      fallbackCascadeCount: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Cross-user access is strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("usageQuota")
      .doc("monthly")
      .set(validCreatePayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDocRef = aliceDb.collection("users").doc(BOB_UID).collection("usageQuota").doc("monthly");

  await assertFails(bobDocRef.get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("usageQuota").get());
  await assertFails(
    bobDocRef.update({
      ecoLiteMode: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDocRef.delete());
});

test("Shadow fields, immutable mutations, forged future timestamps, and inflated grace credits are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb.collection("users").doc(ALICE_UID).collection("usageQuota").doc("monthly");

  // Reject extra/ghost field or @DocumentId 'id' on create
  await assertFails(
    docRef.set({
      ...validCreatePayload(ALICE_UID),
      id: "monthly",
    })
  );

  // Reject forged future timestamp
  await assertFails(
    docRef.set({
      ...validCreatePayload(ALICE_UID),
      createdAt: new Date(Date.now() + 60000),
    })
  );

  // Reject spoofed userId
  await assertFails(docRef.set(validCreatePayload(BOB_UID)));

  // Create valid doc first
  await assertSucceeds(docRef.set(validCreatePayload(ALICE_UID)));

  // Reject mutating immutable createdAt
  await assertFails(
    docRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject claiming > 3 grace credits
  await assertFails(
    docRef.update({
      bonusGraceCredits: 10,
      graceClaimed: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
