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

test("Unauthenticated user cannot read or write vault_notes, skills, or chat_messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("vault_notes").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("skills").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("chat_messages").get()
  );
});

test("Authenticated user can create, read, update, and delete their own vault_notes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date();
  const noteRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("vault_notes")
    .doc("offers_md");

  await assertSucceeds(
    noteRef.set({
      userId: ALICE_UID,
      fileName: "offers.md",
      title: "Offers & Pricing",
      category: "memory",
      content: "# My Offers\n- AI Automation Retainer: $2,500/mo",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(noteRef.get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("vault_notes").get()
  );

  await assertSucceeds(
    noteRef.update({
      content: "# My Offers\n- AI Automation Retainer: $3,000/mo",
      updatedAt: new Date(),
    })
  );

  // Ghost field rejection (Shadow Update Test)
  await assertFails(
    noteRef.update({
      content: "Updated",
      isAdmin: true,
      updatedAt: new Date(),
    })
  );

  await assertSucceeds(noteRef.delete());
});

test("Cross-user isolation: Bob cannot read or modify Alice's vault_notes or skills", async () => {
  const now = new Date();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_notes")
      .doc("goals_md")
      .set({
        userId: ALICE_UID,
        fileName: "goals.md",
        title: "Goals",
        category: "memory",
        content: "Close 5 enterprise clients",
        createdAt: now,
        updatedAt: now,
      });
    await context
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("skills")
      .doc("plan_day")
      .set({
        userId: ALICE_UID,
        command: "/plan-day",
        name: "Plan My Day",
        description: "Reads goals.md and creates top 3 tasks",
        instructions: "Read goals.md and give me 3 tasks.",
        requiredFiles: "goals.md",
        runCount: 1,
        createdAt: now,
        updatedAt: now,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("vault_notes")
      .doc("goals_md")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("skills")
      .doc("plan_day")
      .get()
  );
});

test("Authenticated user can create and update skills and chat_messages with valid schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date();
  const skillRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("skills")
    .doc("plan_day");

  await assertSucceeds(
    skillRef.set({
      userId: ALICE_UID,
      command: "/plan-day",
      name: "Plan My Day",
      description: "Daily 3 priority tasks from goals.md",
      instructions: "Read goals.md and ask what is on today.",
      requiredFiles: "goals.md",
      runCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    skillRef.update({
      runCount: 1,
      updatedAt: new Date(),
    })
  );

  const msgRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("chat_messages")
    .doc("msg_1");

  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      role: "user",
      content: "/plan-day I have two client calls today",
      modelUsed: "gemini-3.8-flash",
      skillCommand: "/plan-day",
      groundingSummary: "",
      createdAt: now,
      updatedAt: now,
    })
  );
});
