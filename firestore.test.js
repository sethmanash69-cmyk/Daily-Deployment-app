const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_dispatcher_1";
const BOB_UID = "bob_dispatcher_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validDeploymentPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    date: "2026-12-10",
    name: "Rajesh Kumar",
    duty: "Main Gate Check",
    location: "Gate 1",
    shift: "Morning",
    createdAt: now,
    updatedAt: now,
    ...overrides,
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

test("Unauthenticated user: cannot read, list, create, update, or delete deployments", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(ALICE_UID)
      .collection("deployments")
      .doc("dep_1")
      .set(validDeploymentPayload(ALICE_UID));
  });

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceCol = unauthDb.collection("users").doc(ALICE_UID).collection("deployments");

  await assertFails(aliceCol.get());
  await assertFails(aliceCol.doc("dep_1").get());
  await assertFails(aliceCol.doc("dep_2").set(validDeploymentPayload(ALICE_UID)));
  await assertFails(
    aliceCol.doc("dep_1").update({
      shift: "Night",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceCol.doc("dep_1").delete());
});

test("Authenticated owner: valid Kotlin create, partial update, optional notes, and delete succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const aliceCol = aliceDb.collection("users").doc(ALICE_UID).collection("deployments");

  // Create without optional notes (mirrors DeploymentRepository.buildCreatePayload with filterValues)
  await assertSucceeds(aliceCol.doc("dep_1").set(validDeploymentPayload(ALICE_UID)));

  // Create with optional notes
  await assertSucceeds(
    aliceCol.doc("dep_2").set(
      validDeploymentPayload(ALICE_UID, {
        name: "Priya Sharma",
        duty: "Control Desk",
        location: "Block A",
        shift: "Evening",
        notes: "Carry radio channel 4",
      })
    )
  );

  // Partial update preserving createdAt and userId
  await assertSucceeds(
    aliceCol.doc("dep_1").update({
      date: "2026-12-10",
      name: "Rajesh Kumar",
      duty: "VIP Gate Escort",
      location: "Gate 2",
      shift: "Evening",
      notes: "Reassigned for evening briefing",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Delete own deployment
  await assertSucceeds(aliceCol.doc("dep_2").delete());
});

test("Authenticated owner: exact Kotlin queries succeed (full list and date-filtered list)", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const col = ctx.firestore().collection("users").doc(ALICE_UID).collection("deployments");
    await col.doc("dep_1").set(validDeploymentPayload(ALICE_UID, { date: "2026-12-10" }));
    await col.doc("dep_2").set(validDeploymentPayload(ALICE_UID, { date: "2026-12-11" }));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const aliceCol = aliceDb.collection("users").doc(ALICE_UID).collection("deployments");

  // Matches DeploymentRepository.observeAllDeployments
  await assertSucceeds(aliceCol.get());

  // Matches DeploymentRepository.uploadAndReplaceByDates & deleteDeploymentsForDate
  await assertSucceeds(aliceCol.where("date", "==", "2026-12-10").get());
});

test("Cross-user isolation: Alice cannot read, list, create, update, or delete Bob's deployments", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("deployments")
      .doc("bob_dep_1")
      .set(validDeploymentPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobCol = aliceDb.collection("users").doc(BOB_UID).collection("deployments");

  await assertFails(bobCol.get());
  await assertFails(bobCol.where("date", "==", "2026-12-10").get());
  await assertFails(bobCol.doc("bob_dep_1").get());
  await assertFails(bobCol.doc("alice_injected").set(validDeploymentPayload(BOB_UID)));
  await assertFails(
    bobCol.doc("bob_dep_1").update({
      duty: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(bobCol.doc("bob_dep_1").delete());
});

test("Red Team bounds: rejects ghost fields, id field, spoofing, immutable mutation, future timestamps, and invalid schemas", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const aliceCol = aliceDb.collection("users").doc(ALICE_UID).collection("deployments");

  await assertSucceeds(aliceCol.doc("dep_valid").set(validDeploymentPayload(ALICE_UID)));

  // Shadow/ghost field on create
  await assertFails(
    aliceCol.doc("dep_ghost").set(validDeploymentPayload(ALICE_UID, { isVerified: true }))
  );

  // @DocumentId `id` field forbidden in body
  await assertFails(
    aliceCol.doc("dep_with_id").set(validDeploymentPayload(ALICE_UID, { id: "dep_with_id" }))
  );

  // Identity spoofing (mismatched userId field)
  await assertFails(
    aliceCol.doc("dep_spoof").set(validDeploymentPayload(BOB_UID))
  );

  // Invalid date format (must be YYYY-MM-DD)
  await assertFails(
    aliceCol.doc("dep_bad_date").set(validDeploymentPayload(ALICE_UID, { date: "10-12-2026" }))
  );

  // Oversized string field (>100 chars for name)
  await assertFails(
    aliceCol.doc("dep_long_name").set(validDeploymentPayload(ALICE_UID, { name: "A".repeat(101) }))
  );

  // Tampered future timestamp
  await assertFails(
    aliceCol.doc("dep_future").set(
      validDeploymentPayload(ALICE_UID, {
        createdAt: new Date(Date.now() + 60000),
        updatedAt: new Date(Date.now() + 60000),
      })
    )
  );

  // Immutable createdAt mutation on update
  await assertFails(
    aliceCol.doc("dep_valid").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Immutable userId mutation on update
  await assertFails(
    aliceCol.doc("dep_valid").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Value poisoning on update (wrong type for name)
  await assertFails(
    aliceCol.doc("dep_valid").update({
      name: 12345,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Resource poisoning (oversized doc ID > 128 chars)
  await assertFails(
    aliceCol.doc("x".repeat(130)).set(validDeploymentPayload(ALICE_UID))
  );
});
