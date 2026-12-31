const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_001";
const BOB_UID = "bob_user_002";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users are denied everywhere", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("conversations").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("projects").get());
});

test("Owner can manage private profile; cross-user denied; extra/id keys denied", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      displayName: "Alice Engineer",
      email: "alice@example.com",
      darkMode: true,
      totalEstimatedTokens: 0,
      totalRequests: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).set({
      displayName: "Alice",
      darkMode: true,
      totalEstimatedTokens: 0,
      totalRequests: 0,
      isAdmin: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      totalEstimatedTokens: 100,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Conversations & messages allow owner CRUD and reject cross-user / bad schema", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  const convRef = alice.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1");
  await assertSucceeds(
    convRef.set({
      title: "Build FastAPI Auth",
      modelId: "gemini-4-hydrogen",
      providerType: "FIREBASE_AI",
      messageCount: 1,
      estimatedTokens: 42,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    bob.collection("users").doc(ALICE_UID).collection("conversations").get()
  );
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_bad").set({
      id: "conv_bad",
      title: "Bad ID key",
      modelId: "gemini-4-hydrogen",
      providerType: "FIREBASE_AI",
      messageCount: 0,
      estimatedTokens: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  const msgRef = convRef.collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      role: "user",
      content: "Design a secure FastAPI auth router",
      modelId: "gemini-4-hydrogen",
      providerType: "FIREBASE_AI",
      tokenEstimate: 10,
      createdAt: now,
    })
  );
  await assertFails(
    msgRef.update({ role: "assistant", content: "Tampered" })
  );
});

test("Projects, files, providers, agent runs, and training blueprints enforce ownership & terminal lock", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  const projRef = alice.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1");
  await assertSucceeds(
    projRef.set({
      name: "Kolistefre Core",
      description: "Modular inference router",
      languageStack: "Kotlin / Python",
      targetPlatform: "FULL_STACK",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    projRef.collection("files").doc("file_1").set({
      path: "app/main.py",
      language: "python",
      content: "from fastapi import FastAPI\napp = FastAPI()\n",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1").get());

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("providers").doc("prov_ollama").set({
      name: "Local Ollama Qwen",
      providerType: "OLLAMA",
      baseUrl: "http://10.0.2.2:11434",
      modelName: "qwen2.5-coder:7b",
      contextWindow: 32768,
      temperature: 0.2,
      createdAt: now,
      updatedAt: now,
    })
  );

  const runRef = alice.collection("users").doc(ALICE_UID).collection("agentRuns").doc("run_1");
  await assertSucceeds(
    runRef.set({
      goal: "Create REST API skeleton",
      modelId: "gemini-4-hydrogen",
      phase: "PLAN",
      summary: "Planned 3 steps",
      planSteps: ["Define models", "Write endpoints", "Add tests"],
      commandsToReview: ["pytest"],
      verificationChecks: ["Unit tests pass"],
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    runRef.update({ phase: "COMPLETE", summary: "Done", updatedAt: new Date(Date.now() - 1000) })
  );
  // Terminal state lock: cannot update COMPLETE run
  await assertFails(
    runRef.update({ phase: "PLAN", summary: "Reopened", updatedAt: new Date(Date.now() - 500) })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("trainingConfigs").doc("cfg_1").set({
      name: "Kolistefre Coder QLoRA",
      jobType: "QLORA_FINETUNE",
      baseModel: "Qwen/Qwen2.5-Coder-7B-Instruct",
      datasetName: "kolistefre-kotlin-v1",
      loraRank: 16,
      learningRate: "2e-4",
      epochs: 3,
      batchSize: 4,
      status: "READY_TO_EXPORT",
      generatedScript: "#!/usr/bin/env python3\nprint('config')\n",
      createdAt: now,
      updatedAt: now,
    })
  );
  // Cannot claim COMPLETED GPU training status directly
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("trainingConfigs").doc("cfg_2").set({
      name: "Fake Run",
      jobType: "LORA_FINETUNE",
      baseModel: "meta-llama/Llama-3.1-8B",
      datasetName: "sample",
      loraRank: 16,
      learningRate: "2e-4",
      epochs: 3,
      batchSize: 4,
      status: "COMPLETED",
      generatedScript: "print('x')",
      createdAt: now,
      updatedAt: now,
    })
  );
});
