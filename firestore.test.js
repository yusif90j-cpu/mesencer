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
const CHARLIE_UID = "charlie_789";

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

test("Unauthenticated user: denied all reads and writes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("directory").where("discoverable", "==", true).get());
  await assertFails(unauthDb.collection("chats").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(
    unauthDb.collection("directory").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      handle: "alice",
      discoverable: true,
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("UserProfile & Directory: PII isolation and split collection enforcement", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);

  // Alice creates private profile with PII (email) and public directory entry without PII
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Chen",
      handle: "alice_chen",
      email: "alice@example.com",
      bio: "Designing mobile apps",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("directory").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice Chen",
      handle: "alice_chen",
      bio: "Designing mobile apps",
      discoverable: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Bob cannot read or list Alice's private user profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());

  // Bob can query discoverable directory entries, but unfiltered directory query fails
  await assertSucceeds(bobDb.collection("directory").where("discoverable", "==", true).get());
  await assertFails(bobDb.collection("directory").get());

  // Shadow update / Ghost field / PII injection into directory rejected
  await assertFails(
    aliceDb.collection("directory").doc(ALICE_UID).update({
      email: "leak@example.com",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("directory").doc(ALICE_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Tampered future timestamp rejected
  await assertFails(
    bobDb.collection("directory").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      handle: "bob_456",
      discoverable: true,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("ChatState: owner-only subcollection read/list/write", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 3000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatState").doc("chat_1").set({
      chatId: "chat_1",
      pinned: true,
      muted: false,
      lastReadAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("chatState").get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatState").doc("chat_1").update({
      pinned: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob cannot list or write Alice's chatState
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("chatState").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("chatState").doc("chat_1").get());
});

test("Direct & Group Chats: creation, member-only queries, messages, edit, and reaction isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t1 = new Date(Date.now() - 10000);
  const t2 = new Date(Date.now() - 5000);
  const t3 = new Date(Date.now() - 1000);

  const chatId = `dm_${ALICE_UID}_${BOB_UID}`;

  // Alice creates a direct chat with Bob (NO @DocumentId `id` field)
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).set({
      chatType: "DIRECT",
      title: "",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      participantNames: { [ALICE_UID]: "Alice Chen", [BOB_UID]: "Bob Lee" },
      lastMessageText: "Say hello",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );

  // Reject extra `id` field on chat create
  await assertFails(
    aliceDb.collection("chats").doc("dm_extra").set({
      id: "dm_extra",
      chatType: "DIRECT",
      title: "",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "",
      lastMessageSenderId: "",
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );

  // Filtered member queries succeed for Alice and Bob; unfiltered fails; Charlie denied
  await assertSucceeds(aliceDb.collection("chats").where("memberUids", "array-contains", ALICE_UID).get());
  await assertSucceeds(bobDb.collection("chats").where("memberUids", "array-contains", BOB_UID).get());
  await assertFails(aliceDb.collection("chats").get());
  await assertFails(charlieDb.collection("chats").doc(chatId).get());

  // Alice sends a message in the chat
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").set({
      chatId,
      senderId: ALICE_UID,
      senderName: "Alice Chen",
      text: "Hey Bob, are we still on for coffee?",
      messageType: "TEXT",
      reactions: {},
      edited: false,
      deleted: false,
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: t2,
      updatedAt: t2,
    })
  );

  // Parent chat preview update by sender succeeds
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).update({
      lastMessageText: "Hey Bob, are we still on for coffee?",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: t2,
      updatedAt: t2,
    })
  );

  // Spoofing senderId or mismatching memberUids in message fails
  await assertFails(
    bobDb.collection("chats").doc(chatId).collection("messages").doc("msg_spoof").set({
      chatId,
      senderId: ALICE_UID,
      senderName: "Alice Chen",
      text: "Spoofed!",
      messageType: "TEXT",
      reactions: {},
      edited: false,
      deleted: false,
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: t2,
      updatedAt: t2,
    })
  );
  await assertFails(
    charlieDb.collection("chats").doc(chatId).collection("messages").doc("msg_outsider").set({
      chatId,
      senderId: CHARLIE_UID,
      senderName: "Charlie",
      text: "Intruder!",
      messageType: "TEXT",
      reactions: {},
      edited: false,
      deleted: false,
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      createdAt: t2,
      updatedAt: t2,
    })
  );

  // Bob reads messages with memberUids filter; unfiltered fails; Charlie fails
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(bobDb.collection("chats").doc(chatId).collection("messages").get());
  await assertFails(charlieDb.collection("chats").doc(chatId).collection("messages").get());
  await assertFails(charlieDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").get());
  await assertFails(
    charlieDb.collection("chats").doc(chatId).collection("messages")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );

  // Bob adds his own reaction; cannot overwrite Alice's reaction key
  await assertSucceeds(
    bobDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").update({
      reactions: { [BOB_UID]: "☕" },
      updatedAt: t3,
    })
  );
  await assertFails(
    bobDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").update({
      reactions: { [BOB_UID]: "☕", [ALICE_UID]: "😡" },
      updatedAt: t3,
    })
  );

  // Bob cannot edit Alice's message text; Alice can edit her own message text
  await assertFails(
    bobDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").update({
      text: "Tampered text",
      edited: true,
      updatedAt: t3,
    })
  );
  await assertSucceeds(
    aliceDb.collection("chats").doc(chatId).collection("messages").doc("msg_1").update({
      text: "Hey Bob, coffee at 4pm?",
      edited: true,
      updatedAt: t3,
    })
  );
});

test("Group & Self chats: group updates, empty group title denial, and self chat lifecycle", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t1 = new Date(Date.now() - 8000);
  const t2 = new Date(Date.now() - 2000);

  // Empty group title rejected
  await assertFails(
    aliceDb.collection("chats").doc("grp_bad").set({
      chatType: "GROUP",
      title: "",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "Group created",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );

  // Valid group creation succeeds
  await assertSucceeds(
    aliceDb.collection("chats").doc("grp_design").set({
      chatType: "GROUP",
      title: "Design Sync",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "Group created",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );

  // Member Bob can rename group and add Charlie; Charlie cannot update before being added
  await assertFails(
    charlieDb.collection("chats").doc("grp_design").update({
      title: "Hijacked",
      updatedAt: t2,
    })
  );
  await assertSucceeds(
    bobDb.collection("chats").doc("grp_design").update({
      title: "Design & Product",
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob", [CHARLIE_UID]: "Charlie" },
      updatedAt: t2,
    })
  );

  // Saved Messages (SELF) chat can be created and deleted by owner only
  await assertSucceeds(
    aliceDb.collection("chats").doc(`self_${ALICE_UID}`).set({
      chatType: "SELF",
      title: "Saved Messages",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID],
      participantNames: { [ALICE_UID]: "Alice" },
      lastMessageText: "Personal notes",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );
  await assertFails(bobDb.collection("chats").doc(`self_${ALICE_UID}`).delete());
  await assertSucceeds(aliceDb.collection("chats").doc(`self_${ALICE_UID}`).delete());
});

test("AI_BOT (Дверь): owner can create, send bot_dver messages, and delete; bot spoofing in DIRECT fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const t1 = new Date(Date.now() - 8000);
  const t2 = new Date(Date.now() - 2000);
  const aiChatId = `ai_${ALICE_UID}_dver`;

  await assertSucceeds(
    aliceDb.collection("chats").doc(aiChatId).set({
      chatType: "AI_BOT",
      title: "Дверь",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID],
      participantNames: { [ALICE_UID]: "Alice", bot_dver: "Дверь" },
      lastMessageText: "Привет! Я Дверь.",
      lastMessageSenderId: "bot_dver",
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );

  // Alice can write Дверь's welcome/reply message and update chat preview
  await assertSucceeds(
    aliceDb.collection("chats").doc(aiChatId).collection("messages").doc("msg_bot").set({
      chatId: aiChatId,
      senderId: "bot_dver",
      senderName: "Дверь",
      text: "Привет! Я Дверь.",
      messageType: "TEXT",
      reactions: {},
      edited: false,
      deleted: false,
      memberUids: [ALICE_UID],
      createdAt: t1,
      updatedAt: t1,
    })
  );
  await assertSucceeds(
    aliceDb.collection("chats").doc(aiChatId).update({
      lastMessageText: "Отвечаю!",
      lastMessageSenderId: "bot_dver",
      lastMessageAt: t2,
      updatedAt: t2,
    })
  );

  // Bob cannot read or write Alice's Дверь chat
  await assertFails(bobDb.collection("chats").doc(aiChatId).get());
  await assertFails(bobDb.collection("chats").doc(aiChatId).delete());

  // Spoofing bot_dver inside a DIRECT chat is denied
  const dmId = `dm_${ALICE_UID}_${BOB_UID}`;
  await assertSucceeds(
    aliceDb.collection("chats").doc(dmId).set({
      chatType: "DIRECT",
      title: "",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "Hi",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );
  await assertFails(
    aliceDb.collection("chats").doc(dmId).collection("messages").doc("msg_fake_bot").set({
      chatId: dmId,
      senderId: "bot_dver",
      senderName: "Дверь",
      text: "Impersonation",
      messageType: "TEXT",
      reactions: {},
      edited: false,
      deleted: false,
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: t2,
      updatedAt: t2,
    })
  );

  await assertSucceeds(aliceDb.collection("chats").doc(aiChatId).delete());
});

test("Developer Mode (8912), Reports with 3 messages, and User Moderation enforcement", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const t1 = new Date(Date.now() - 8000);
  const t2 = new Date(Date.now() - 4000);
  const t3 = new Date(Date.now() - 1000);

  // Setup Alice & Bob directory entries (Bob hidden discoverable=false)
  await assertSucceeds(
    aliceDb.collection("directory").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      handle: "alice",
      discoverable: true,
      createdAt: t1,
      updatedAt: t1,
    })
  );
  await assertSucceeds(
    bobDb.collection("directory").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      handle: "bob",
      discoverable: false,
      createdAt: t1,
      updatedAt: t1,
    })
  );

  // Setup DM chat between Alice and Bob
  const dmId = `dm_${ALICE_UID}_${BOB_UID}`;
  await assertSucceeds(
    aliceDb.collection("chats").doc(dmId).set({
      chatType: "DIRECT",
      title: "",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      participantNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "Hello",
      lastMessageSenderId: ALICE_UID,
      lastMessageAt: t1,
      createdAt: t1,
      updatedAt: t1,
    })
  );

  // Alice cannot self-escalate moderationStatus on her own directory doc
  await assertFails(
    aliceDb.collection("directory").doc(ALICE_UID).update({
      moderationStatus: "WARNED",
      updatedAt: t2,
    })
  );

  // Wrong developer code fails; correct code 8912 succeeds for Charlie
  await assertFails(
    charlieDb.collection("developers").doc(CHARLIE_UID).set({
      userId: CHARLIE_UID,
      accessCode: "0000",
      createdAt: t1,
      updatedAt: t1,
    })
  );
  await assertSucceeds(
    charlieDb.collection("developers").doc(CHARLIE_UID).set({
      userId: CHARLIE_UID,
      accessCode: "8912",
      createdAt: t1,
      updatedAt: t1,
    })
  );
  // Developer claim document cannot be read back directly
  await assertFails(charlieDb.collection("developers").doc(CHARLIE_UID).get());

  // Alice files a report on Bob with 3 recent messages
  await assertSucceeds(
    aliceDb.collection("reports").doc("rep_1").set({
      reporterUid: ALICE_UID,
      reporterName: "Alice",
      reportedUserId: BOB_UID,
      reportedUserName: "Bob",
      reportedUserHandle: "bob",
      chatId: dmId,
      reason: "Спам в личные сообщения",
      recentMessages: ["Первое сообщение", "Второе сообщение", "Третье сообщение"],
      status: "OPEN",
      actionTaken: "NONE",
      createdAt: t2,
      updatedAt: t2,
    })
  );

  // Report with > 3 messages or self-report fails
  await assertFails(
    aliceDb.collection("reports").doc("rep_too_many").set({
      reporterUid: ALICE_UID,
      reporterName: "Alice",
      reportedUserId: BOB_UID,
      reportedUserName: "Bob",
      reportedUserHandle: "bob",
      reason: "Спам",
      recentMessages: ["1", "2", "3", "4"],
      status: "OPEN",
      actionTaken: "NONE",
      createdAt: t2,
      updatedAt: t2,
    })
  );
  await assertFails(
    aliceDb.collection("reports").doc("rep_self").set({
      reporterUid: ALICE_UID,
      reporterName: "Alice",
      reportedUserId: ALICE_UID,
      reportedUserName: "Alice",
      reportedUserHandle: "alice",
      reason: "Self",
      recentMessages: [],
      status: "OPEN",
      actionTaken: "NONE",
      createdAt: t2,
      updatedAt: t2,
    })
  );

  // Non-developer Bob cannot read or list Alice's report or all hidden directory users
  await assertFails(bobDb.collection("reports").doc("rep_1").get());
  await assertFails(bobDb.collection("reports").get());
  await assertFails(bobDb.collection("directory").get());

  // Developer Charlie can list ALL directory entries (even discoverable=false) and ALL reports
  const allUsersSnap = await assertSucceeds(charlieDb.collection("directory").get());
  if (allUsersSnap.size !== 2) {
    throw new Error(`Expected 2 users in directory for developer, got ${allUsersSnap.size}`);
  }
  const allReportsSnap = await assertSucceeds(charlieDb.collection("reports").get());
  if (allReportsSnap.size !== 1) {
    throw new Error(`Expected 1 report for developer, got ${allReportsSnap.size}`);
  }

  // Developer Charlie bans Bob and resolves the report
  await assertSucceeds(
    charlieDb.collection("directory").doc(BOB_UID).update({
      discoverable: false,
      moderationStatus: "BANNED",
      moderationNote: "Нарушение правил общения 6+",
      moderatedAt: t3,
      moderatedBy: CHARLIE_UID,
      updatedAt: t3,
    })
  );
  await assertSucceeds(
    charlieDb.collection("reports").doc("rep_1").update({
      status: "RESOLVED",
      actionTaken: "BANNED",
      developerNote: "Аккаунт заблокирован после проверки 3 сообщений",
      reviewedBy: CHARLIE_UID,
      updatedAt: t3,
    })
  );

  // Banned Bob cannot send new messages and cannot restore discoverable=true himself
  await assertFails(
    bobDb.collection("chats").doc(dmId).collection("messages").doc("msg_banned").set({
      chatId: dmId,
      senderId: BOB_UID,
      senderName: "Bob",
      text: "Trying while banned",
      messageType: "TEXT",
      reactions: {},
      edited: false,
      deleted: false,
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: t3,
      updatedAt: t3,
    })
  );
  await assertFails(
    bobDb.collection("directory").doc(BOB_UID).update({
      discoverable: true,
      updatedAt: t3,
    })
  );

  // Developer Charlie unbans Bob; Bob can message again
  await assertSucceeds(
    charlieDb.collection("directory").doc(BOB_UID).update({
      discoverable: true,
      moderationStatus: "ACTIVE",
      moderationNote: "Ограничения сняты",
      moderatedAt: t3,
      moderatedBy: CHARLIE_UID,
      updatedAt: t3,
    })
  );
  await assertSucceeds(
    bobDb.collection("chats").doc(dmId).collection("messages").doc("msg_unbanned").set({
      chatId: dmId,
      senderId: BOB_UID,
      senderName: "Bob",
      text: "Back after unban",
      messageType: "TEXT",
      reactions: {},
      edited: false,
      deleted: false,
      memberUids: [ALICE_UID, BOB_UID],
      createdAt: t3,
      updatedAt: t3,
    })
  );
});



