const { describe, it, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");

const PROJECT_ID = "solstice-rules-test";
const ADMIN_EMAIL = "muthuraj20122003@gmail.com";

let testEnv;

function tsNow() {
  return new Date(Date.now() - 1000);
}

function validUserProfile(overrides = {}) {
  const now = tsNow();
  return {
    displayName: "Alex Mercer",
    preferredName: "Alex",
    adaptationSeed: "seed_a9f8c7d6e5b4",
    adaptationFingerprint: "Warm wit, concise late-night cadence",
    analyticsConsent: true,
    chatAdaptationConsent: false,
    consentVersion: "1.0",
    consentReviewed: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validCompanionDoc(companionId = "aria", overrides = {}) {
  const now = tsNow();
  return {
    companionId,
    stage: "NEW_ACQUAINTANCE",
    bondScore: 4,
    trustScore: 10,
    warmthScore: 12,
    turnsCount: 2,
    proposalStatus: "NONE",
    uniqueTraitVariant: "dry-banter-soft-listener-v3",
    adaptationNotes: "Prefers chill banter",
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validTelemetryEvent(overrides = {}) {
  return {
    eventType: "chat_turn",
    companionId: "aria",
    situation: "CASUAL_WARM",
    voiceMode: "text",
    latencyMs: 920,
    adaptationDelta: 1.5,
    createdAt: tsNow(),
    ...overrides,
  };
}

function validChatSample(overrides = {}) {
  return {
    companionId: "luna",
    userSnippet: "Long day at work today.",
    replySnippet: "Kick your shoes off first. Tell me what drained you.",
    situation: "STRESSED_VENT",
    relationshipStage: "FRIEND",
    createdAt: tsNow(),
    ...overrides,
  };
}

function validAdminTrace(overrides = {}) {
  return {
    companionId: "aria",
    modelUsed: "nvidia/llama-3.3-nemotron-super-49b-v1.5",
    question: "How was your evening?",
    chainOfThought: "Keep it warm, natural, playful, zero AI meta.",
    reply: "Quiet till you texted. Now it's better.",
    whatsappDispatched: false,
    dispatchStatus: "queued",
    createdAt: tsNow(),
    ...overrides,
  };
}

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: "127.0.0.1",
      port: 8085,
      rules: fs.readFileSync("firestore.rules", "utf8"),
    },
  });
});

after(async () => {
  await testEnv.cleanup();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

describe("Solstice Firestore Security Rules", () => {
  it("allows owner CRUD on user profile while blocking adaptationSeed tampering and role injection", async () => {
    const aliceDb = testEnv.authenticatedContext("alice_uid", {
      email: "alice@example.com",
      email_verified: true,
    }).firestore();

    const profileRef = aliceDb.collection("users").doc("alice_uid");
    await assertSucceeds(profileRef.set(validUserProfile()));
    await assertSucceeds(profileRef.get());

    // Valid update of consent & preferredName
    await assertSucceeds(
      profileRef.update({
        preferredName: "Lex",
        chatAdaptationConsent: true,
        updatedAt: tsNow(),
      })
    );

    // Rejects tampering with immutable adaptationSeed
    await assertFails(
      profileRef.update({
        adaptationSeed: "hacked_seed_12345",
        updatedAt: tsNow(),
      })
    );

    // Rejects injecting unauthorized role field
    await assertFails(
      profileRef.update({
        role: "admin",
        updatedAt: tsNow(),
      })
    );

    // Owner can delete (GDPR erasure)
    await assertSucceeds(profileRef.delete());
  });

  it("denies unauthenticated users and cross-user reads/writes", async () => {
    const aliceDb = testEnv.authenticatedContext("alice_uid", {
      email: "alice@example.com",
      email_verified: true,
    }).firestore();
    const bobDb = testEnv.authenticatedContext("bob_uid", {
      email: "bob@example.com",
      email_verified: true,
    }).firestore();
    const anonDb = testEnv.unauthenticatedContext().firestore();

    await assertSucceeds(aliceDb.collection("users").doc("alice_uid").set(validUserProfile()));
    await assertFails(anonDb.collection("users").doc("alice_uid").get());
    await assertFails(bobDb.collection("users").doc("alice_uid").get());
    await assertFails(aliceDb.collection("users").get());
    await assertFails(bobDb.collection("users").doc("alice_uid").set(validUserProfile()));
  });

  it("enforces exclusive Aria (admin) and Luna (bguy54411) access plus brick-by-brick Nora progression", async () => {
    const userDb = testEnv.authenticatedContext("user_1", {
      email: "regular@example.com",
      email_verified: true,
    }).firestore();

    // Regular user CANNOT access Aria or Luna at all
    await assertFails(
      userDb.collection("users").doc("user_1").collection("companions").doc("aria").set(validCompanionDoc("aria"))
    );
    await assertFails(
      userDb.collection("users").doc("user_1").collection("companions").doc("luna").set(validCompanionDoc("luna"))
    );

    // Regular user CAN start Nora at NEW_ACQUAINTANCE
    await assertSucceeds(
      userDb.collection("users").doc("user_1").collection("companions").doc("nora").set(validCompanionDoc("nora"))
    );

    // Regular user CANNOT skip Nora straight to MARRIED_WIFE without earning bond, trust, turns, and accepted proposal
    await assertFails(
      userDb.collection("users").doc("user_1").collection("companions").doc("nora").update({
        stage: "MARRIED_WIFE",
        bondScore: 10,
        trustScore: 10,
        turnsCount: 1,
        updatedAt: tsNow(),
      })
    );

    // Regular user CAN reach MARRIED_WIFE on Nora once brick-by-brick milestones + accepted proposal are met
    await assertSucceeds(
      userDb.collection("users").doc("user_1").collection("companions").doc("nora").update({
        stage: "MARRIED_WIFE",
        bondScore: 112,
        trustScore: 88,
        warmthScore: 92,
        turnsCount: 30,
        proposalStatus: "ACCEPTED",
        updatedAt: tsNow(),
      })
    );

    // Verified Admin (muthuraj20122003@gmail.com) gets exclusive Aria in Default Wife Mode, CANNOT access Luna
    const adminDb = testEnv.authenticatedContext("admin_uid", {
      email: ADMIN_EMAIL,
      email_verified: true,
    }).firestore();
    await assertSucceeds(
      adminDb.collection("users").doc("admin_uid").collection("companions").doc("aria").set(
        validCompanionDoc("aria", { stage: "MARRIED_WIFE", proposalStatus: "ACCEPTED" })
      )
    );
    await assertFails(
      adminDb.collection("users").doc("admin_uid").collection("companions").doc("luna").set(
        validCompanionDoc("luna", { stage: "MARRIED_WIFE", proposalStatus: "ACCEPTED" })
      )
    );

    // Verified Luna owner (bguy54411@gmail.com) gets exclusive Luna in Default Wife Mode, CANNOT access Aria
    const lunaOwnerDb = testEnv.authenticatedContext("luna_owner_uid", {
      email: "bguy54411@gmail.com",
      email_verified: true,
    }).firestore();
    await assertSucceeds(
      lunaOwnerDb.collection("users").doc("luna_owner_uid").collection("companions").doc("luna").set(
        validCompanionDoc("luna", { stage: "MARRIED_WIFE", proposalStatus: "ACCEPTED" })
      )
    );
    await assertFails(
      lunaOwnerDb.collection("users").doc("luna_owner_uid").collection("companions").doc("aria").set(
        validCompanionDoc("aria", { stage: "MARRIED_WIFE", proposalStatus: "ACCEPTED" })
      )
    );
  });

  it("allows owner CRUD on opt-in telemetry_events and chat_samples and denies cross-user access", async () => {
    const aliceDb = testEnv.authenticatedContext("alice_uid", {
      email: "alice@example.com",
      email_verified: true,
    }).firestore();
    const bobDb = testEnv.authenticatedContext("bob_uid", {
      email: "bob@example.com",
      email_verified: true,
    }).firestore();

    const telRef = aliceDb.collection("users").doc("alice_uid").collection("telemetry_events").doc("evt_1");
    await assertSucceeds(telRef.set(validTelemetryEvent()));
    await assertSucceeds(aliceDb.collection("users").doc("alice_uid").collection("telemetry_events").get());
    await assertFails(bobDb.collection("users").doc("alice_uid").collection("telemetry_events").doc("evt_1").get());
    await assertFails(telRef.update({ latencyMs: 500 }));
    await assertSucceeds(telRef.delete());

    const sampleRef = aliceDb.collection("users").doc("alice_uid").collection("chat_samples").doc("sample_1");
    await assertSucceeds(sampleRef.set(validChatSample()));
    await assertSucceeds(aliceDb.collection("users").doc("alice_uid").collection("chat_samples").get());
    await assertFails(bobDb.collection("users").doc("alice_uid").collection("chat_samples").doc("sample_1").get());
    await assertSucceeds(sampleRef.delete());
  });

  it("restricts /admin_traces strictly to verified admin email only", async () => {
    const adminDb = testEnv.authenticatedContext("admin_uid", {
      email: ADMIN_EMAIL,
      email_verified: true,
    }).firestore();
    const unverifiedAdminDb = testEnv.authenticatedContext("fake_admin_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    }).firestore();
    const regularDb = testEnv.authenticatedContext("alice_uid", {
      email: "alice@example.com",
      email_verified: true,
    }).firestore();

    const traceRef = adminDb.collection("admin_traces").doc("trace_001");
    await assertSucceeds(traceRef.set(validAdminTrace()));
    await assertSucceeds(traceRef.get());
    await assertSucceeds(adminDb.collection("admin_traces").get());
    await assertSucceeds(
      traceRef.update({
        whatsappDispatched: true,
        dispatchStatus: "sent_via_cloud_api",
      })
    );

    // Unverified admin email & regular user are strictly blocked
    await assertFails(unverifiedAdminDb.collection("admin_traces").doc("trace_001").get());
    await assertFails(unverifiedAdminDb.collection("admin_traces").doc("trace_002").set(validAdminTrace()));
    await assertFails(regularDb.collection("admin_traces").doc("trace_001").get());
    await assertFails(regularDb.collection("admin_traces").get());
    await assertFails(regularDb.collection("admin_traces").doc("trace_003").set(validAdminTrace()));
  });
});
