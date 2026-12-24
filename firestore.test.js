const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const CHARLIE_UID = "charlie_uid_789";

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

// --- 1. Unauthenticated Access Denial ---

test("Unauthenticated user cannot read or write profiles, library, or chat collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Hacker",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("favorites").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("playlists").get()
  );
  await assertFails(
    unauthDb.collection("chat_users").where("discoverable", "==", true).get()
  );
  await assertFails(unauthDb.collection("friend_requests").get());
  await assertFails(unauthDb.collection("friendships").get());
  await assertFails(unauthDb.collection("chat_rooms").get());
});

// --- 2. UserProfile Rules & PII Isolation ---

test("Authenticated owner can create, read, and partially update own profile", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Janiru",
      email: "janiru@example.com",
      photoUrl: "https://example.com/photo.jpg",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Janiru H.",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(aliceDb.collection("users").get());
});

test("UserProfile rejects cross-user access, ghost fields, immutable mutation, and future timestamps", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Pwned",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice",
      isAdmin: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

// --- 3. Favorites & Playlists Subcollections ---

test("Authenticated owner can manage favorites and playlists; cross-user denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("favorites").get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("favorites")
      .doc("dQw4w9WgXcQ")
      .set({
        userId: ALICE_UID,
        trackId: "dQw4w9WgXcQ",
        title: "Never Gonna Give You Up",
        artist: "Rick Astley",
        durationMs: 213000,
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("favorites").get()
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("playlists")
      .doc("pl_1")
      .set({
        userId: ALICE_UID,
        name: "Christmas Chill",
        trackCount: 12,
        createdAt: created,
        updatedAt: created,
      })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("playlists").get()
  );
});

// --- 4. Secure Chat Directory (chat_users) ---

test("Chat directory allows discoverable user listing, enforces owner writes, rejects unfiltered list", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("chat_users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      emailLower: "alice@example.com",
      discoverable: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    bobDb.collection("chat_users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      emailLower: "bob@example.com",
      discoverable: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Filtered discoverable directory query succeeds
  await assertSucceeds(
    aliceDb.collection("chat_users").where("discoverable", "==", true).get()
  );

  // Unfiltered directory query fails
  await assertFails(aliceDb.collection("chat_users").get());

  // Bob cannot overwrite Alice's directory entry
  await assertFails(
    bobDb.collection("chat_users").doc(ALICE_UID).update({
      displayName: "Hacked Alice",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

// --- 5. Friend Requests & Friendships Gate ---

test("Friend request flow enforces recipient acceptance before friendship and DM creation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Seed directory entries
  await assertSucceeds(
    aliceDb.collection("chat_users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      emailLower: "alice@example.com",
      discoverable: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    bobDb.collection("chat_users").doc(BOB_UID).set({
      userId: BOB_UID,
      displayName: "Bob",
      emailLower: "bob@example.com",
      discoverable: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice CANNOT create a DM with Bob before friendship is accepted!
  const dmRoomId = `dm_${ALICE_UID}_${BOB_UID}`;
  await assertFails(
    aliceDb.collection("chat_rooms").doc(dmRoomId).set({
      groupChat: false,
      name: "Bob",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "",
      lastMessageType: "system",
      lastSenderId: "",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice CANNOT forge a friendship without an accepted request!
  const pairId = `${ALICE_UID}_${BOB_UID}`;
  await assertFails(
    aliceDb.collection("friendships").doc(pairId).set({
      userAId: ALICE_UID,
      userAName: "Alice",
      userAEmail: "alice@example.com",
      userBId: BOB_UID,
      userBName: "Bob",
      userBEmail: "bob@example.com",
      memberUids: [ALICE_UID, BOB_UID],
      createdBy: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice sends friend request to Bob
  const reqId = `${ALICE_UID}_${BOB_UID}`;
  await assertSucceeds(
    aliceDb.collection("friend_requests").doc(reqId).set({
      fromUid: ALICE_UID,
      toUid: BOB_UID,
      fromName: "Alice",
      fromEmail: "alice@example.com",
      toName: "Bob",
      toEmail: "bob@example.com",
      participantUids: [ALICE_UID, BOB_UID],
      status: "pending",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Charlie cannot read Alice->Bob friend request
  await assertFails(charlieDb.collection("friend_requests").doc(reqId).get());

  // Alice (sender) CANNOT self-accept her own request!
  await assertFails(
    aliceDb.collection("friend_requests").doc(reqId).update({
      status: "accepted",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob atomically accepts request + creates friendship via WriteBatch
  const batch = bobDb.batch();
  const now = new Date(Date.now() - 1000);
  batch.update(bobDb.collection("friend_requests").doc(reqId), {
    status: "accepted",
    updatedAt: now,
  });
  batch.set(bobDb.collection("friendships").doc(pairId), {
    userAId: ALICE_UID,
    userAName: "Alice",
    userAEmail: "alice@example.com",
    userBId: BOB_UID,
    userBName: "Bob",
    userBEmail: "bob@example.com",
    memberUids: [ALICE_UID, BOB_UID],
    createdBy: BOB_UID,
    createdAt: now,
    updatedAt: now,
  });
  await assertSucceeds(batch.commit());

  // Terminal state lock: Bob cannot mutate accepted request back to declined
  await assertFails(
    bobDb.collection("friend_requests").doc(reqId).update({
      status: "declined",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Participant-filtered queries succeed; unfiltered list fails
  await assertSucceeds(
    aliceDb
      .collection("friend_requests")
      .where("participantUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(aliceDb.collection("friend_requests").get());

  await assertSucceeds(
    aliceDb
      .collection("friendships")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );
  await assertFails(aliceDb.collection("friendships").get());

  // Now Alice CAN create the 1-on-1 DM room with Bob!
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(dmRoomId).set({
      groupChat: false,
      name: "Bob",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "",
      lastMessageType: "system",
      lastSenderId: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Charlie cannot read Alice & Bob's DM room
  await assertFails(charlieDb.collection("chat_rooms").doc(dmRoomId).get());
});

// --- 6. Group Chats, Voice Messages, & View-Once Auto-Wiping Photos ---

test("Messages enforce membership, support voice & view-once photo wipe, and block non-members", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Alice creates a Group Chat with Bob
  const groupId = "grp_music_squad_01";
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).set({
      groupChat: true,
      name: "Music Squad",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "Group created",
      lastMessageType: "system",
      lastSenderId: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Member-filtered room list succeeds; unfiltered fails
  await assertSucceeds(
    bobDb
      .collection("chat_rooms")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(bobDb.collection("chat_rooms").get());

  // Alice sends a View-Once photo
  const msgRefAlice = aliceDb
    .collection("chat_rooms")
    .doc(groupId)
    .collection("messages")
    .doc("msg_onetime_1");

  await assertSucceeds(
    msgRefAlice.set({
      roomId: groupId,
      senderId: ALICE_UID,
      senderName: "Alice",
      memberUids: [ALICE_UID, BOB_UID],
      type: "one_time_photo",
      text: "Secret concert snap",
      mediaBase64: "SGVsbG9Xb3JsZEJhc2U2NA==",
      mediaDurationMs: 0,
      oneTime: true,
      consumed: false,
      viewedBy: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice sends a Voice message
  await assertSucceeds(
    aliceDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_voice_1")
      .set({
        roomId: groupId,
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID],
        type: "voice",
        text: "",
        mediaBase64: "QUFDX1ZPSUNFX0RBVEE=",
        mediaDurationMs: 4200,
        oneTime: false,
        consumed: false,
        viewedBy: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Charlie (non-member) cannot read or post messages in this group
  await assertFails(
    charlieDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_onetime_1")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .get()
  );
  await assertFails(
    charlieDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_hack")
      .set({
        roomId: groupId,
        senderId: CHARLIE_UID,
        senderName: "Charlie",
        memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
        type: "text",
        text: "Intruder",
        mediaBase64: "",
        mediaDurationMs: 0,
        oneTime: false,
        consumed: false,
        viewedBy: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Bob lists messages with memberUids filter
  await assertSucceeds(
    bobDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );

  // Sender (Alice) cannot prematurely mark own View-Once photo as consumed
  await assertFails(
    msgRefAlice.update({
      consumed: true,
      viewedBy: [ALICE_UID],
      mediaBase64: "",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Recipient (Bob) opens View-Once photo -> marks consumed & wipes mediaBase64
  const msgRefBob = bobDb
    .collection("chat_rooms")
    .doc(groupId)
    .collection("messages")
    .doc("msg_onetime_1");

  // Must wipe mediaBase64 to empty string (cannot keep photo data when marking consumed)
  await assertFails(
    msgRefBob.update({
      consumed: true,
      viewedBy: [BOB_UID],
      mediaBase64: "STILL_HERE",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    msgRefBob.update({
      consumed: true,
      viewedBy: [BOB_UID],
      mediaBase64: "",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal-state lock: once consumed, cannot be updated again
  await assertFails(
    msgRefBob.update({
      consumed: true,
      viewedBy: [BOB_UID],
      mediaBase64: "",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob updates room preview after sending a reply
  await assertSucceeds(
    bobDb.collection("chat_rooms").doc(groupId).update({
      lastMessageText: "Nice photo!",
      lastMessageType: "text",
      lastSenderId: BOB_UID,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

// --- 8. Community Shared Lyrics Rules ---

test("Shared lyrics: unauthenticated blocked, signed-in can read & contribute, only contributor can edit/delete", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 3000);
  const lyricsId = "dQw4w9WgXcQ";

  const validLyrics = {
    trackId: lyricsId,
    trackTitle: "Sanda Renu",
    artistName: "Kasun Kalhara",
    lyricsText: "[00:12.00] Sanda renu galana\n[00:18.50] Me raa yame",
    synced: true,
    contributorUid: ALICE_UID,
    contributorName: "Alice",
    createdAt: created,
    updatedAt: created,
  };

  // Unauthenticated read & write denied
  await assertFails(unauthDb.collection("shared_lyrics").doc(lyricsId).get());
  await assertFails(unauthDb.collection("shared_lyrics").doc(lyricsId).set(validLyrics));

  // Spoofed contributorUid denied
  await assertFails(
    bobDb.collection("shared_lyrics").doc(lyricsId).set(validLyrics)
  );

  // Alice contributes lyrics cleanly
  await assertSucceeds(
    aliceDb.collection("shared_lyrics").doc(lyricsId).set(validLyrics)
  );

  // Bob (another signed-in JH Music user) can read by trackId, but cannot bulk-list
  await assertSucceeds(bobDb.collection("shared_lyrics").doc(lyricsId).get());
  await assertFails(bobDb.collection("shared_lyrics").get());

  // Bob cannot overwrite or delete Alice's contribution
  await assertFails(
    bobDb.collection("shared_lyrics").doc(lyricsId).update({
      lyricsText: "Vandalized",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("shared_lyrics").doc(lyricsId).delete());

  // Alice can update her own contributed lyrics
  await assertSucceeds(
    aliceDb.collection("shared_lyrics").doc(lyricsId).update({
      lyricsText: "[00:12.00] Sanda renu galana\n[00:18.50] Me raa yame (edited)",
      synced: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Alice can delete her own contribution
  await assertSucceeds(aliceDb.collection("shared_lyrics").doc(lyricsId).delete());
});

// --- 9. Communities, Official Feedback Community, Permissions, Replies & Mentions ---

test("Communities allow public join, enforce onlyAdminsCanMessage, support replies/@mentions & developer admin", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const devDb = testEnv
    .authenticatedContext("dev_uid_001", { email: "janiruhansaga2025@gmail.com", email_verified: true })
    .firestore();
  const created = new Date(Date.now() - 4000);

  // Alice updates her nickname, memberTag, and privacy settings (hideEmail: true requires empty emailLower)
  await assertSucceeds(
    aliceDb.collection("chat_users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      nickname: "DJ Alice",
      memberTag: "Music Lover",
      emailLower: "",
      discoverable: true,
      hideEmail: true,
      allowGroupInvites: "friends_only",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice CANNOT hijack/bootstrap the Official JH Music Developer Feedback Community
  const officialId = "jh_music_official_community";
  await assertFails(
    aliceDb.collection("chat_rooms").doc(officialId).set({
      groupChat: true,
      community: true,
      officialCommunity: true,
      publicJoin: true,
      name: "Hijacked Official Community",
      description: "Unauthorized!",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "DJ Alice" },
      memberTags: { [ALICE_UID]: "Music Lover" },
      adminUids: [ALICE_UID],
      onlyAdminsCanMessage: false,
      onlyAdminsCanEditInfo: true,
      membersCanInvite: true,
      lastMessageText: "Hijacked",
      lastMessageType: "system",
      lastSenderId: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Verified Developer bootstraps the Official JH Music Developer Feedback Community
  await assertSucceeds(
    devDb.collection("chat_rooms").doc(officialId).set({
      groupChat: true,
      community: true,
      officialCommunity: true,
      publicJoin: true,
      name: "JH Music Official Community",
      description: "Send feedback directly to the JH Music developer!",
      createdBy: "dev_uid_001",
      memberUids: ["dev_uid_001"],
      memberNames: { dev_uid_001: "Janiru" },
      memberTags: { dev_uid_001: "Developer" },
      adminUids: ["dev_uid_001"],
      onlyAdminsCanMessage: false,
      onlyAdminsCanEditInfo: true,
      membersCanInvite: true,
      lastMessageText: "Welcome to JH Music Official Community!",
      lastMessageType: "system",
      lastSenderId: "dev_uid_001",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice self-joins cleanly (adding ONLY herself)
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(officialId).update({
      memberUids: ["dev_uid_001", ALICE_UID],
      memberNames: { dev_uid_001: "Janiru", [ALICE_UID]: "DJ Alice" },
      memberTags: { dev_uid_001: "Developer", [ALICE_UID]: "Music Lover" },
      updatedAt: new Date(Date.now() - 2800),
    })
  );

  // Bob can browse public communities via publicJoin filter
  await assertSucceeds(
    bobDb.collection("chat_rooms").where("publicJoin", "==", true).get()
  );

  // Bob can self-join the public community (adding ONLY himself)
  await assertSucceeds(
    bobDb.collection("chat_rooms").doc(officialId).update({
      memberUids: ["dev_uid_001", ALICE_UID, BOB_UID],
      memberNames: { dev_uid_001: "Janiru", [ALICE_UID]: "DJ Alice", [BOB_UID]: "Bob" },
      memberTags: { dev_uid_001: "Developer", [ALICE_UID]: "Music Lover", [BOB_UID]: "VIP" },
      updatedAt: new Date(Date.now() - 2500),
    })
  );

  // Bob CANNOT spoof non-admin permission escalation or delete Official Community
  await assertFails(
    bobDb.collection("chat_rooms").doc(officialId).update({
      onlyAdminsCanMessage: true,
      updatedAt: new Date(Date.now() - 2000),
    })
  );
  await assertFails(bobDb.collection("chat_rooms").doc(officialId).delete());

  // Bob posts a message with quote reply + @mention + senderTag inside public community
  await assertSucceeds(
    bobDb
      .collection("chat_rooms")
      .doc(officialId)
      .collection("messages")
      .doc("msg_feedback_1")
      .set({
        roomId: officialId,
        senderId: BOB_UID,
        senderName: "Bob",
        senderTag: "VIP",
        memberUids: ["dev_uid_001", ALICE_UID, BOB_UID],
        publicCommunity: true,
        type: "text",
        text: "@DJ Alice Loving the 8D audio feature!",
        replyToMessageId: "msg_welcome",
        replyToSenderName: "DJ Alice",
        replyToText: "Share your suggestions here!",
        mentionedUids: [ALICE_UID],
        mediaBase64: "",
        mediaDurationMs: 0,
        oneTime: false,
        consumed: false,
        viewedBy: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Developer (verified janiruhansaga2025@gmail.com) toggles onlyAdminsCanMessage on Official Community
  await assertSucceeds(
    devDb.collection("chat_rooms").doc(officialId).update({
      onlyAdminsCanMessage: true,
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // When onlyAdminsCanMessage is true, Bob (non-admin) is BLOCKED from posting!
  await assertFails(
    bobDb
      .collection("chat_rooms")
      .doc(officialId)
      .collection("messages")
      .doc("msg_blocked_by_perm")
      .set({
        roomId: officialId,
        senderId: BOB_UID,
        senderName: "Bob",
        memberUids: [ALICE_UID, BOB_UID, "dev_uid_001"],
        publicCommunity: true,
        type: "text",
        text: "Should be blocked",
        mediaBase64: "",
        mediaDurationMs: 0,
        oneTime: false,
        consumed: false,
        viewedBy: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Developer (admin) CAN post announcement while onlyAdminsCanMessage is true
  await assertSucceeds(
    devDb
      .collection("chat_rooms")
      .doc(officialId)
      .collection("messages")
      .doc("msg_dev_announce")
      .set({
        roomId: officialId,
        senderId: "dev_uid_001",
        senderName: "Janiru",
        senderTag: "Developer",
        memberUids: [ALICE_UID, BOB_UID, "dev_uid_001"],
        publicCommunity: true,
        type: "text",
        text: "v1.6 update is coming soon!",
        mediaBase64: "",
        mediaDurationMs: 0,
        oneTime: false,
        consumed: false,
        viewedBy: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  // Any signed-in member can read public community messages via publicCommunity filter
  await assertSucceeds(
    devDb
      .collection("chat_rooms")
      .doc(officialId)
      .collection("messages")
      .where("publicCommunity", "==", true)
      .get()
  );

  // Public community messages CANNOT be deleted by non-sender via relay auto-cleanup
  await assertFails(
    aliceDb
      .collection("chat_rooms")
      .doc(officialId)
      .collection("messages")
      .doc("msg_feedback_1")
      .delete()
  );
});

// --- 10. Private Relay Auto-Cleanup (Google Drive Archive Flow) & View-Once Exclusion ---

test("Private group relay auto-cleanup allows deletion only after all members archive, and blocks View-Once archival", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 4000);

  const groupId = "grp_private_drive_sync";
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).set({
      groupChat: true,
      community: false,
      officialCommunity: false,
      publicJoin: false,
      name: "Private Trio",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      memberNames: {
        [ALICE_UID]: "Alice",
        [BOB_UID]: "Bob",
        [CHARLIE_UID]: "Charlie",
      },
      lastMessageText: "Group created",
      lastMessageType: "system",
      lastSenderId: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice sends a normal message pre-marked archivedBy: [ALICE_UID]
  const msgPath = aliceDb
    .collection("chat_rooms")
    .doc(groupId)
    .collection("messages")
    .doc("msg_private_1");
  await assertSucceeds(
    msgPath.set({
      roomId: groupId,
      senderId: ALICE_UID,
      senderName: "Alice",
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      type: "text",
      text: "Backed up to our own Google Drives!",
      mediaBase64: "",
      mediaDurationMs: 0,
      oneTime: false,
      consumed: false,
      viewedBy: [],
      archivedBy: [ALICE_UID],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob CANNOT delete before Charlie has received & archived it
  const bobMsgRef = bobDb
    .collection("chat_rooms")
    .doc(groupId)
    .collection("messages")
    .doc("msg_private_1");
  await assertFails(bobMsgRef.delete());

  // Bob acknowledges saving locally / to Google Drive
  await assertSucceeds(
    bobMsgRef.update({
      archivedBy: [ALICE_UID, BOB_UID],
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Bob CANNOT duplicate-append himself
  await assertFails(
    bobMsgRef.update({
      archivedBy: [ALICE_UID, BOB_UID, BOB_UID],
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Now Charlie (the final member) archives locally and cleans up the Firestore relay doc!
  const charlieMsgRef = charlieDb
    .collection("chat_rooms")
    .doc(groupId)
    .collection("messages")
    .doc("msg_private_1");
  await assertSucceeds(charlieMsgRef.delete());

  // View-Once photo MUST NOT allow archivedBy on create or update, and recipient CANNOT delete it via relay cleanup
  await assertFails(
    aliceDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_once_bad")
      .set({
        roomId: groupId,
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
        type: "one_time_photo",
        text: "",
        mediaBase64: "U0VDUkVU",
        mediaDurationMs: 0,
        oneTime: true,
        consumed: false,
        viewedBy: [],
        archivedBy: [ALICE_UID],
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertSucceeds(
    aliceDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_once_ok")
      .set({
        roomId: groupId,
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
        type: "one_time_photo",
        text: "",
        mediaBase64: "U0VDUkVU",
        mediaDurationMs: 0,
        oneTime: true,
        consumed: false,
        viewedBy: [],
        createdAt: created,
        updatedAt: created,
      })
  );

  await assertFails(
    bobDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_once_ok")
      .update({
        archivedBy: [BOB_UID],
        updatedAt: new Date(Date.now() - 1000),
      })
  );
  await assertFails(
    bobDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_once_ok")
      .delete()
  );
});

// --- 11. Public Playlists (YouTube Music-style Community Discovery) ---

test("Public playlists: signed-in users can discover & play, only creator can publish/edit/delete, unauthenticated blocked", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 3000);
  const plId = `pub_${ALICE_UID}_1`;

  const validPublicPlaylist = {
    creatorUid: ALICE_UID,
    creatorName: "DJ Alice",
    creatorPhotoUrl: "https://example.com/alice.png",
    localPlaylistId: 1,
    name: "Sinhala Late Night Vibes",
    description: "Best chill acoustic Sinhala songs",
    coverUrl: "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
    publicPlaylist: true,
    trackCount: 1,
    tracks: [
      {
        trackId: "abc123",
        title: "Sanda Renu",
        artist: "Kasun Kalhara",
        album: "Single",
        durationMs: 240000,
        thumbnailUrl: "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
      },
    ],
    createdAt: created,
    updatedAt: created,
  };

  // Unauthenticated read/write blocked
  await assertFails(unauthDb.collection("public_playlists").doc(plId).set(validPublicPlaylist));
  await assertFails(unauthDb.collection("public_playlists").where("publicPlaylist", "==", true).get());

  // Spoofed creatorUid blocked
  await assertFails(bobDb.collection("public_playlists").doc(plId).set(validPublicPlaylist));

  // Alice publishes her playlist publicly
  await assertSucceeds(aliceDb.collection("public_playlists").doc(plId).set(validPublicPlaylist));

  // Bob can browse public playlists via single-field query and read the document
  await assertSucceeds(
    bobDb.collection("public_playlists").where("publicPlaylist", "==", true).get()
  );
  await assertSucceeds(bobDb.collection("public_playlists").doc(plId).get());

  // Bob cannot edit or delete Alice's public playlist
  await assertFails(
    bobDb.collection("public_playlists").doc(plId).update({
      name: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(bobDb.collection("public_playlists").doc(plId).delete());

  // Alice updates tracks and title cleanly
  await assertSucceeds(
    aliceDb.collection("public_playlists").doc(plId).update({
      name: "Sinhala Late Night Vibes 2026",
      trackCount: 2,
      tracks: [
        ...validPublicPlaylist.tracks,
        {
          trackId: "def456",
          title: "Oba Ha",
          artist: "Mihindu Ariyaratne",
          album: "",
          durationMs: 215000,
          thumbnailUrl: "",
        },
      ],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Alice unpublishes (deletes) her public playlist
  await assertSucceeds(aliceDb.collection("public_playlists").doc(plId).delete());
});

// --- 12. Friends-Only Live Listening Presence ---

test("Listening presence: only owner and accepted friends can read/list, strangers blocked, privacy off enforces empty track", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 3000);

  const alicePlaying = {
    userId: ALICE_UID,
    displayName: "DJ Alice",
    photoUrl: "https://example.com/alice.png",
    listening: true,
    shareEnabled: true,
    trackId: "abc123",
    trackTitle: "Sanda Renu",
    trackArtist: "Kasun Kalhara",
    trackThumbnailUrl: "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
    trackDurationMs: 240000,
    playableOnline: true,
    friendUids: [BOB_UID],
    createdAt: created,
    updatedAt: created,
  };

  // Unauthenticated blocked
  await assertFails(unauthDb.collection("listening_presence").doc(ALICE_UID).set(alicePlaying));

  // Bob cannot spoof Alice's listening presence
  await assertFails(bobDb.collection("listening_presence").doc(ALICE_UID).set(alicePlaying));

  // Alice publishes live listening presence with Bob as accepted friend
  await assertSucceeds(aliceDb.collection("listening_presence").doc(ALICE_UID).set(alicePlaying));

  // Bob (accepted friend) can get & list Alice's listening presence
  await assertSucceeds(bobDb.collection("listening_presence").doc(ALICE_UID).get());
  await assertSucceeds(
    bobDb.collection("listening_presence").where("friendUids", "array-contains", BOB_UID).get()
  );

  // Charlie (NOT a friend) is strictly blocked from reading or listing Alice's presence
  await assertFails(charlieDb.collection("listening_presence").doc(ALICE_UID).get());
  await assertFails(charlieDb.collection("listening_presence").get());

  // Alice pauses playback -> Not listening right now
  await assertSucceeds(
    aliceDb.collection("listening_presence").doc(ALICE_UID).update({
      listening: false,
      trackId: "",
      trackTitle: "",
      trackArtist: "",
      trackDurationMs: 0,
      playableOnline: false,
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Privacy invariant: when shareEnabled is false, listening MUST be false and track fields empty
  await assertFails(
    aliceDb.collection("listening_presence").doc(ALICE_UID).update({
      shareEnabled: false,
      listening: true,
      trackTitle: "Leaked Song",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("listening_presence").doc(ALICE_UID).update({
      shareEnabled: false,
      listening: false,
      trackId: "",
      trackTitle: "",
      trackArtist: "",
      trackDurationMs: 0,
      playableOnline: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

// --- 13. Public Playlist Likes, Unlikes & Trending Save Counter ---

test("Public playlists enforce atomic self-only likes/unlikes and +1 save increments while blocking tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 3000);
  const plId = `pub_${ALICE_UID}_99`;

  const playlist = {
    creatorUid: ALICE_UID,
    creatorName: "DJ Alice",
    localPlaylistId: 99,
    name: "Top Sinhala Acoustic",
    publicPlaylist: true,
    trackCount: 1,
    tracks: [
      {
        trackId: "song1",
        title: "Sanda Renu",
        artist: "Kasun Kalhara",
        album: "",
        durationMs: 210000,
        thumbnailUrl: "",
      },
    ],
    likedByUids: [],
    likesCount: 0,
    savesCount: 0,
    createdAt: created,
    updatedAt: created,
  };

  // Alice cannot pre-inflate likesCount on create
  await assertFails(
    aliceDb.collection("public_playlists").doc(plId).set({
      ...playlist,
      likesCount: 500,
    })
  );

  // Valid create succeeds
  await assertSucceeds(aliceDb.collection("public_playlists").doc(plId).set(playlist));

  // Bob likes Alice's playlist
  await assertSucceeds(
    bobDb.collection("public_playlists").doc(plId).update({
      likedByUids: [BOB_UID],
      likesCount: 1,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Charlie cannot forge Bob's unlike or inflate likesCount
  await assertFails(
    charlieDb.collection("public_playlists").doc(plId).update({
      likedByUids: [CHARLIE_UID],
      likesCount: 1,
      updatedAt: new Date(Date.now() - 1800),
    })
  );
  await assertFails(
    charlieDb.collection("public_playlists").doc(plId).update({
      likedByUids: [BOB_UID, CHARLIE_UID],
      likesCount: 99,
      updatedAt: new Date(Date.now() - 1800),
    })
  );

  // Charlie likes cleanly (adds only self)
  await assertSucceeds(
    charlieDb.collection("public_playlists").doc(plId).update({
      likedByUids: [BOB_UID, CHARLIE_UID],
      likesCount: 2,
      updatedAt: new Date(Date.now() - 1600),
    })
  );

  // Bob unlikes cleanly (removes only self)
  await assertSucceeds(
    bobDb.collection("public_playlists").doc(plId).update({
      likedByUids: [CHARLIE_UID],
      likesCount: 1,
      updatedAt: new Date(Date.now() - 1400),
    })
  );

  // Bob cannot alter playlist name while liking
  await assertFails(
    bobDb.collection("public_playlists").doc(plId).update({
      name: "Hacked Playlist",
      likedByUids: [CHARLIE_UID, BOB_UID],
      likesCount: 2,
      updatedAt: new Date(Date.now() - 1200),
    })
  );

  // Save counter increments by exactly +1 with savedByUids deduplication (cannot jump by +10 or double-save)
  await assertFails(
    bobDb.collection("public_playlists").doc(plId).update({
      savedByUids: [BOB_UID],
      savesCount: 10,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    bobDb.collection("public_playlists").doc(plId).update({
      savedByUids: [BOB_UID],
      savesCount: 1,
      updatedAt: new Date(Date.now() - 800),
    })
  );
  // Bob CANNOT inflate savesCount a second time
  await assertFails(
    bobDb.collection("public_playlists").doc(plId).update({
      savedByUids: [BOB_UID, BOB_UID],
      savesCount: 2,
      updatedAt: new Date(Date.now() - 600),
    })
  );
});

// --- 13. Live Active App Users Presence (/app_presence/{userId}) ---

test("AppPresence: unauthenticated denied; owner writes heartbeat; signed-in reads active==true only", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 4000);

  // Unauthenticated cannot read or write
  await assertFails(unauthDb.collection("app_presence").where("active", "==", true).get());
  await assertFails(
    unauthDb.collection("app_presence").doc(ALICE_UID).set({
      userId: ALICE_UID,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice creates her own active heartbeat (matches CloudLibraryRepository.updateAppPresence)
  await assertSucceeds(
    aliceDb.collection("app_presence").doc(ALICE_UID).set({
      userId: ALICE_UID,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice cannot inject extra PII fields like email or displayName
  await assertFails(
    aliceDb.collection("app_presence").doc(ALICE_UID).update({
      active: true,
      email: "alice@example.com",
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Bob cannot overwrite Alice's presence document
  await assertFails(
    bobDb.collection("app_presence").doc(ALICE_UID).update({
      active: false,
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Bob creates his own active heartbeat
  await assertSucceeds(
    bobDb.collection("app_presence").doc(BOB_UID).set({
      userId: BOB_UID,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Filtered active == true query succeeds (matches Kotlin observeActiveAppPresences)
  await assertSucceeds(
    aliceDb.collection("app_presence").where("active", "==", true).get()
  );

  // Unfiltered list query on /app_presence MUST fail (rules are not filters)
  await assertFails(aliceDb.collection("app_presence").get());

  // Alice updates active -> false when app goes to background
  await assertSucceeds(
    aliceDb.collection("app_presence").doc(ALICE_UID).update({
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice cannot tamper with immutable createdAt
  await assertFails(
    aliceDb.collection("app_presence").doc(ALICE_UID).update({
      active: true,
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot direct-get Alice's inactive presence doc
  await assertFails(bobDb.collection("app_presence").doc(ALICE_UID).get());
});

// --- 14. Live App Release Broadcast (/app_config/latest_release) ---

test("AppReleaseConfig: unauthenticated denied; only developer writes; signed-in users get; HTTPS & immutable createdAt enforced", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com" }).firestore();
  const devUid = "dev_uid_001";
  const devDb = testEnv
    .authenticatedContext(devUid, { email: "janiruhansaga2025@gmail.com", email_verified: true })
    .firestore();
  const created = new Date(Date.now() - 4000);

  const validRelease = {
    latestVersionCode: 24,
    latestVersionName: "1.6.4",
    releaseNotes: "Unstretched artwork, glowing orb seekbar, and live update broadcast.",
    downloadUrl: "https://github.com/janiruhansaga/Music.app/releases/latest",
    updatedByUid: devUid,
    createdAt: created,
    updatedAt: created,
  };

  // Unauthenticated read & write denied
  await assertFails(unauthDb.collection("app_config").doc("latest_release").get());
  await assertFails(unauthDb.collection("app_config").doc("latest_release").set(validRelease));

  // Regular signed-in user CANNOT write release config
  await assertFails(
    aliceDb.collection("app_config").doc("latest_release").set({
      ...validRelease,
      updatedByUid: ALICE_UID,
    })
  );

  // Developer CANNOT publish insecure http:// download URL
  await assertFails(
    devDb.collection("app_config").doc("latest_release").set({
      ...validRelease,
      downloadUrl: "http://evil.example.com/app.apk",
    })
  );

  // Developer CANNOT write arbitrary config document IDs
  await assertFails(
    devDb.collection("app_config").doc("other_doc").set(validRelease)
  );

  // Developer creates /app_config/latest_release cleanly
  await assertSucceeds(
    devDb.collection("app_config").doc("latest_release").set(validRelease)
  );

  // Any signed-in user can direct-get /app_config/latest_release, but CANNOT list /app_config
  await assertSucceeds(aliceDb.collection("app_config").doc("latest_release").get());
  await assertFails(aliceDb.collection("app_config").get());

  // Regular user cannot update or delete release config
  await assertFails(
    aliceDb.collection("app_config").doc("latest_release").update({
      latestVersionCode: 99,
      updatedByUid: ALICE_UID,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("app_config").doc("latest_release").delete());

  // Developer cannot tamper with immutable createdAt
  await assertFails(
    devDb.collection("app_config").doc("latest_release").update({
      latestVersionCode: 25,
      latestVersionName: "1.6.5",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Developer updates release config cleanly (preserving createdAt)
  await assertSucceeds(
    devDb.collection("app_config").doc("latest_release").update({
      latestVersionCode: 25,
      latestVersionName: "1.6.5",
      releaseNotes: "New update pushed live!",
      downloadUrl: "https://github.com/janiruhansaga/Music.app/releases/latest",
      updatedByUid: devUid,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Even developer cannot delete latest_release doc
  await assertFails(devDb.collection("app_config").doc("latest_release").delete());
});

// --- 15. User Cloud Auto-Backup & Reinstall Restore (/users/{userId}/backups/{backupId}) ---

test("UserCloudBackup: owner-only create/get/list/update/delete; blocks unauth, cross-user, bad IDs, immutable tampering & oversized payloads", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 4000);

  const validMusicBackup = {
    userId: ALICE_UID,
    backupType: "music_history",
    schemaVersion: 1,
    payloadBase64: "H4sIAAAAAAAAA6tWKkktLlGyUlAqS8wpTtVRKi1OLfJMUbJSMDQwMFLSUUrOT8lPLQKK6SjVAgA=",
    sizeBytes: 420,
    itemCount: 45,
    historyCount: 25,
    searchCount: 10,
    favoriteCount: 8,
    playlistCount: 2,
    encrypted: false,
    createdAt: created,
    updatedAt: created,
  };

  // Unauthenticated read & write denied
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").set(validMusicBackup)
  );

  // Arbitrary backupId rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("random_doc").set({
      ...validMusicBackup,
      backupType: "music_history",
    })
  );

  // Mismatched backupType vs docId rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive").set(validMusicBackup)
  );

  // Oversized payloadBase64 (> 700,000 chars) rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").set({
      ...validMusicBackup,
      payloadBase64: "A".repeat(700001),
    })
  );

  // Bob cannot write into Alice's backups subcollection
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").set({
      ...validMusicBackup,
      userId: BOB_UID,
    })
  );

  // Alice creates her music_history backup cleanly
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").set(validMusicBackup)
  );

  // Alice creates her chat_archive backup cleanly
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive").set({
      ...validMusicBackup,
      backupType: "chat_archive",
      encrypted: true,
      historyCount: 0,
      searchCount: 0,
      favoriteCount: 0,
      playlistCount: 0,
      itemCount: 120,
    })
  );

  // Alice can get and list her own backups
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").get()
  );

  // Bob CANNOT get, list, update, or delete Alice's backups
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("backups").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").update({
      itemCount: 999,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").delete()
  );

  // Alice cannot inject ghost fields or mutate immutable createdAt / backupType
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").update({
      itemCount: 50,
      extraField: "hack",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").update({
      backupType: "chat_archive",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice updates her music_history backup cleanly (preserving createdAt & userId & backupType)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").update({
      schemaVersion: 1,
      payloadBase64: "H4sIAAAAAAAAA6tWKkktLlGyUlAqS8wpTtVRKi1OLfJMUbJSMDQwMFLSUUrOT8lPLQKK6SjVAgB=",
      sizeBytes: 512,
      itemCount: 52,
      historyCount: 30,
      searchCount: 12,
      favoriteCount: 8,
      playlistCount: 2,
      encrypted: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Alice can delete her own backup
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("music_history").delete()
  );
});

// --- 16. Real-Time Collaborative Group Jam Sessions (/jam_sessions/{sessionId}) ---

test("GroupJam: Host starts session, friends join by code/invite, build group songs, react, transfer host & end with terminal lock", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const code = "7K4P9X";
  const sessionId = `jam_${code}`;

  const validSession = {
    roomCode: code,
    name: "Friday Night Sinhala Jam",
    createdBy: ALICE_UID,
    hostUid: ALICE_UID,
    hostName: "Alice",
    active: true,
    guestsCanAdd: true,
    guestsCanControl: false,
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice" },
    memberPhotos: {},
    invitedUids: [BOB_UID],
    currentTrackId: "track_1",
    currentTrackTitle: "Sanda Renu",
    currentTrackArtist: "Kasun Kalhara",
    currentTrackThumbnailUrl: "https://i.ytimg.com/vi/track_1/hqdefault.jpg",
    currentTrackDurationMs: 240000,
    currentQueueIndex: 0,
    playing: true,
    positionMs: 12000,
    playbackUpdatedAtMs: Date.now() - 2000,
    queue: [
      {
        entryId: "e1",
        trackId: "track_1",
        title: "Sanda Renu",
        artist: "Kasun Kalhara",
        album: "Single",
        durationMs: 240000,
        thumbnailUrl: "https://i.ytimg.com/vi/track_1/hqdefault.jpg",
        addedByUid: ALICE_UID,
        addedByName: "Alice",
        addedAtMs: Date.now() - 4000,
      },
    ],
    createdAt: created,
    updatedAt: created,
  };

  // Unauthenticated blocked
  await assertFails(unauthDb.collection("jam_sessions").doc(sessionId).set(validSession));
  await assertFails(unauthDb.collection("jam_sessions").doc(sessionId).get());

  // Mismatched doc ID vs roomCode blocked
  await assertFails(
    aliceDb.collection("jam_sessions").doc("jam_WRONG1").set(validSession)
  );

  // Spoofed hostUid blocked on create
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).set(validSession)
  );

  // Alice starts the Group Jam and becomes Host
  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(sessionId).set(validSession)
  );

  // Unfiltered list on jam_sessions MUST fail
  await assertFails(bobDb.collection("jam_sessions").get());

  // Bob sees the live Jam via invitedUids filter & Alice sees via memberUids filter
  await assertSucceeds(
    bobDb.collection("jam_sessions").where("invitedUids", "array-contains", BOB_UID).get()
  );
  await assertSucceeds(
    aliceDb.collection("jam_sessions").where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Bob CANNOT hijack hostUid while joining
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      hostUid: BOB_UID,
      hostName: "Bob",
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Bob joins the Group Jam cleanly (adds ONLY himself)
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      memberPhotos: {},
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Charlie (NOT a member yet) CANNOT add songs to the queue or send reactions
  await assertFails(
    charlieDb.collection("jam_sessions").doc(sessionId).update({
      lastReactionEmoji: "🔥",
      lastReactionBy: "Charlie",
      lastReactionAtMs: Date.now() - 2500,
      updatedAt: new Date(Date.now() - 2500),
    })
  );

  // Bob (joined guest) collaboratively adds a song to the group queue (guestsCanAdd == true)
  const queueWithBobSong = [
    ...validSession.queue,
    {
      entryId: "e2",
      trackId: "track_2",
      title: "Oba Ha",
      artist: "Mihindu Ariyaratne",
      album: "",
      durationMs: 215000,
      thumbnailUrl: "",
      addedByUid: BOB_UID,
      addedByName: "Bob",
      addedAtMs: Date.now() - 2500,
    },
  ];
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      queue: queueWithBobSong,
      updatedAt: new Date(Date.now() - 2500),
    })
  );

  // Bob sends a live emoji reaction (bound to lastReactionByUid == BOB_UID)
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      lastReactionEmoji: "🔥",
      lastReactionBy: "Bob",
      lastReactionByUid: BOB_UID,
      lastReactionAtMs: Date.now() - 2200,
      updatedAt: new Date(Date.now() - 2200),
    })
  );

  // Bob CANNOT control playback while guestsCanControl == false
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      playing: false,
      positionMs: 45000,
      playbackUpdatedAtMs: Date.now() - 2000,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Alice (Host) turns on Co-DJ playback control and syncs playback
  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(sessionId).update({
      guestsCanControl: true,
      playing: true,
      positionMs: 30000,
      playbackUpdatedAtMs: Date.now() - 1800,
      updatedAt: new Date(Date.now() - 1800),
    })
  );

  // Now Bob (Co-DJ) CAN pause/seek playback
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      playing: false,
      positionMs: 35000,
      playbackUpdatedAtMs: Date.now() - 1600,
      updatedAt: new Date(Date.now() - 1600),
    })
  );

  // Alice (Host) locks guestsCanAdd = false -> Bob is blocked from editing queue
  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(sessionId).update({
      guestsCanAdd: false,
      updatedAt: new Date(Date.now() - 1400),
    })
  );
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      queue: validSession.queue,
      updatedAt: new Date(Date.now() - 1200),
    })
  );

  // Alice transfers Host crown to Bob!
  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(sessionId).update({
      hostUid: BOB_UID,
      hostName: "Bob",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Now Alice is a guest and can leave cleanly
  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(sessionId).update({
      memberUids: [BOB_UID],
      memberNames: { [BOB_UID]: "Bob" },
      memberPhotos: {},
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Bob (new Host) ends the Group Jam (active -> false)
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      active: false,
      playing: false,
      updatedAt: new Date(Date.now() - 600),
    })
  );

  // Terminal state lock: once active == false, even Host cannot mutate it further
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      active: true,
      updatedAt: new Date(Date.now() - 400),
    })
  );
});

// --- 17. Multi-Device Sessions (/users/{userId}/devices/{deviceId}) ---

test("UserDeviceSession: owner can link 2 devices simultaneously, list, update, and unlink; unauth and cross-user blocked", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 8000);

  const device1 = {
    userId: ALICE_UID,
    deviceId: "dev_phone_primary_01",
    deviceName: "Samsung Galaxy S24",
    osVersion: "Android 14",
    active: true,
    createdAt: created,
    updatedAt: created,
  };
  const device2 = {
    userId: ALICE_UID,
    deviceId: "dev_tablet_second_02",
    deviceName: "Xiaomi Pad 6",
    osVersion: "Android 14",
    active: true,
    createdAt: created,
    updatedAt: created,
  };

  // Unauthenticated access denied
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("devices").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).set(device1)
  );

  // Alice links BOTH Device 1 and Device 2 simultaneously
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).set(device1)
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(device2.deviceId).set(device2)
  );

  // Owner can list all linked devices and get individual sessions
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("devices").get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(device2.deviceId).get()
  );

  // Owner can partially update active status and heartbeat timestamp on Device 1
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).update({
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's devices
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("devices").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).update({
      active: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).delete()
  );

  // Reject ghost fields, mismatched deviceId, immutable mutation, and future timestamps
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_ghost_03").set({
      ...device1,
      deviceId: "dev_ghost_03",
      isAdmin: true,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_mismatch_03").set({
      ...device1,
      deviceId: "dev_other_id",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).update({
      deviceId: "dev_hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(device1.deviceId).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_future_04").set({
      ...device1,
      deviceId: "dev_future_04",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Owner can cleanly unlink Device 2 on sign-out or from Settings
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(device2.deviceId).delete()
  );
});

// --- 17. Chat GIF Messages & Self-Only Emoji Reactions ---

test("Chat GIF messages validate HTTPS mediaUrl and emoji reactions enforce self-only uid mutations", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const groupId = "grp_gif_reactions_01";

  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).set({
      groupChat: true,
      name: "GIF & Emoji Lounge",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "Group created",
      lastMessageType: "system",
      lastSenderId: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid animated GIF message with HTTPS mediaUrl succeeds
  const gifRefAlice = aliceDb
    .collection("chat_rooms")
    .doc(groupId)
    .collection("messages")
    .doc("msg_gif_valid");
  await assertSucceeds(
    gifRefAlice.set({
      roomId: groupId,
      senderId: ALICE_UID,
      senderName: "Alice",
      memberUids: [ALICE_UID, BOB_UID],
      type: "gif",
      text: "Party Popper",
      mediaBase64: "",
      mediaUrl: "https://fonts.gstatic.com/s/e/notoemoji/latest/1f389/512.gif",
      mediaDurationMs: 0,
      oneTime: false,
      consumed: false,
      viewedBy: [],
      reactions: {},
      createdAt: created,
      updatedAt: created,
    })
  );

  // Updating room lastMessageType to 'gif' succeeds
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).update({
      lastMessageText: "GIF • Party Popper",
      lastMessageType: "gif",
      lastSenderId: ALICE_UID,
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Non-HTTPS mediaUrl (http:// or javascript:) is rejected
  await assertFails(
    aliceDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_gif_http")
      .set({
        roomId: groupId,
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID],
        type: "gif",
        text: "Bad URL",
        mediaBase64: "",
        mediaUrl: "http://example.com/bad.gif",
        mediaDurationMs: 0,
        oneTime: false,
        consumed: false,
        viewedBy: [],
        reactions: {},
        createdAt: created,
        updatedAt: created,
      })
  );

  // Non-empty reactions on initial create are rejected
  await assertFails(
    aliceDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_gif_forged_react")
      .set({
        roomId: groupId,
        senderId: ALICE_UID,
        senderName: "Alice",
        memberUids: [ALICE_UID, BOB_UID],
        type: "gif",
        text: "Forged",
        mediaBase64: "",
        mediaUrl: "https://fonts.gstatic.com/s/e/notoemoji/latest/1f389/512.gif",
        mediaDurationMs: 0,
        oneTime: false,
        consumed: false,
        viewedBy: [],
        reactions: { [BOB_UID]: "🔥" },
        createdAt: created,
        updatedAt: created,
      })
  );

  // Bob (member) adds his own emoji reaction
  const gifRefBob = bobDb
    .collection("chat_rooms")
    .doc(groupId)
    .collection("messages")
    .doc("msg_gif_valid");
  await assertSucceeds(
    gifRefBob.update({
      reactions: { [BOB_UID]: "❤️" },
      updatedAt: new Date(Date.now() - 2500),
    })
  );

  // Alice adds her own emoji reaction while preserving Bob's reaction
  await assertSucceeds(
    gifRefAlice.update({
      reactions: { [BOB_UID]: "❤️", [ALICE_UID]: "😂" },
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Alice CANNOT tamper with or delete Bob's reaction key
  await assertFails(
    gifRefAlice.update({
      reactions: { [BOB_UID]: "😡", [ALICE_UID]: "😂" },
      updatedAt: new Date(Date.now() - 1500),
    })
  );
  await assertFails(
    gifRefAlice.update({
      reactions: { [ALICE_UID]: "😂" },
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Bob removes his own reaction cleanly while keeping Alice's reaction
  await assertSucceeds(
    gifRefBob.update({
      reactions: { [ALICE_UID]: "😂" },
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Charlie (non-member) cannot react to the message
  await assertFails(
    charlieDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .doc("msg_gif_valid")
      .update({
        reactions: { [ALICE_UID]: "😂", [CHARLIE_UID]: "🔥" },
        updatedAt: new Date(Date.now() - 500),
      })
  );
});

// --- 18. Security Audit Remediation Tests (Auth Verification, Kicked Members, Map Diffs, Allowlists, Jam Protections) ---

test("Security Audit: Unverified developer email is rejected across app_config, official community, and shared_lyrics moderation", async () => {
  const unverifiedDevUid = "unverified_dev_uid";
  const unverifiedDevDb = testEnv
    .authenticatedContext(unverifiedDevUid, {
      email: "janiruhansaga2025@gmail.com",
      email_verified: false,
    })
    .firestore();
  const verifiedDevDb = testEnv
    .authenticatedContext("verified_dev_uid", {
      email: "janiruhansaga2025@gmail.com",
      email_verified: true,
    })
    .firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Unverified developer CANNOT write /app_config/latest_release
  await assertFails(
    unverifiedDevDb.collection("app_config").doc("latest_release").set({
      latestVersionCode: 99,
      latestVersionName: "9.9.9",
      releaseNotes: "Spoofed release",
      downloadUrl: "https://github.com/janiruhansaga/Music.app/releases/latest",
      updatedByUid: unverifiedDevUid,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Even verified developer CANNOT publish untrusted HTTPS downloadUrl outside allowlist
  await assertFails(
    verifiedDevDb.collection("app_config").doc("latest_release").set({
      latestVersionCode: 99,
      latestVersionName: "9.9.9",
      releaseNotes: "Untrusted mirror",
      downloadUrl: "https://evil.example.com/malicious.apk",
      updatedByUid: "verified_dev_uid",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Unverified developer CANNOT create Official Community
  await assertFails(
    unverifiedDevDb.collection("chat_rooms").doc("jh_music_official_community").set({
      groupChat: true,
      community: true,
      officialCommunity: true,
      publicJoin: true,
      name: "Official",
      createdBy: unverifiedDevUid,
      memberUids: [unverifiedDevUid],
      memberNames: { [unverifiedDevUid]: "Fake Dev" },
      lastMessageText: "Hi",
      lastMessageType: "system",
      lastSenderId: unverifiedDevUid,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Shared lyrics moderation: verified developer can delete abusive lyrics; unverified cannot
  await assertSucceeds(
    aliceDb.collection("shared_lyrics").doc("track_mod_test").set({
      trackId: "track_mod_test",
      trackTitle: "Test Song",
      artistName: "Test Artist",
      lyricsText: "Abusive text",
      synced: false,
      contributorUid: ALICE_UID,
      contributorName: "Alice",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(unverifiedDevDb.collection("shared_lyrics").doc("track_mod_test").delete());
  await assertSucceeds(verifiedDevDb.collection("shared_lyrics").doc("track_mod_test").delete());
});

test("Security Audit: chat_users enforces emailLower binding to token and clears emailLower when hideEmail is true", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true })
    .firestore();
  const created = new Date(Date.now() - 4000);

  // Spoofed emailLower mismatching auth token MUST fail
  await assertFails(
    aliceDb.collection("chat_users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      emailLower: "victim@example.com",
      discoverable: true,
      hideEmail: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // hideEmail: true with non-empty emailLower MUST fail (prevents directory PII leak)
  await assertFails(
    aliceDb.collection("chat_users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      emailLower: "alice@example.com",
      discoverable: true,
      hideEmail: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // hideEmail: true with empty emailLower SUCCEEDS
  await assertSucceeds(
    aliceDb.collection("chat_users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      emailLower: "",
      discoverable: true,
      hideEmail: true,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Security Audit: Kicked chat member loses message read/list/react/View-Once/delete access; untrusted GIF URL & sender/map spoofing blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 6000);
  const groupId = "grp_kick_security_01";

  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).set({
      groupChat: true,
      name: "Secure Group",
      createdBy: ALICE_UID,
      adminUids: [ALICE_UID],
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob", [CHARLIE_UID]: "Charlie" },
      memberTags: { [ALICE_UID]: "Admin", [BOB_UID]: "Member", [CHARLIE_UID]: "Member" },
      membersCanInvite: true,
      lastMessageText: "Created",
      lastMessageType: "system",
      lastSenderId: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob CANNOT impersonate Alice in lastSenderId
  await assertFails(
    bobDb.collection("chat_rooms").doc(groupId).update({
      lastMessageText: "Spoofed!",
      lastMessageType: "text",
      lastSenderId: ALICE_UID,
      updatedAt: new Date(Date.now() - 4000),
    })
  );

  // Bob CANNOT overwrite Alice's display name or tag during Action 4 self-sync
  await assertFails(
    bobDb.collection("chat_rooms").doc(groupId).update({
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      memberNames: { [ALICE_UID]: "Hacked Alice", [BOB_UID]: "Bob", [CHARLIE_UID]: "Charlie" },
      memberTags: { [ALICE_UID]: "Admin", [BOB_UID]: "Member", [CHARLIE_UID]: "Member" },
      updatedAt: new Date(Date.now() - 3800),
    })
  );

  // Untrusted HTTPS GIF URL (outside Noto Emoji / Wikimedia allowlist) MUST fail
  await assertFails(
    aliceDb.collection("chat_rooms").doc(groupId).collection("messages").doc("msg_bad_gif").set({
      roomId: groupId,
      senderId: ALICE_UID,
      senderName: "Alice",
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      type: "gif",
      text: "Tracking pixel",
      mediaBase64: "",
      mediaUrl: "https://evil.tracker.example.com/pixel.gif",
      mediaDurationMs: 0,
      oneTime: false,
      consumed: false,
      viewedBy: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice sends a private text message & View-Once photo while Bob is still a member
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).collection("messages").doc("msg_hist_1").set({
      roomId: groupId,
      senderId: ALICE_UID,
      senderName: "Alice",
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      type: "text",
      text: "Private secret",
      mediaBase64: "",
      mediaDurationMs: 0,
      oneTime: false,
      consumed: false,
      viewedBy: [],
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).collection("messages").doc("msg_once_kick").set({
      roomId: groupId,
      senderId: ALICE_UID,
      senderName: "Alice",
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      type: "one_time_photo",
      text: "",
      mediaBase64: "U0VDUkVU",
      mediaDurationMs: 0,
      oneTime: true,
      consumed: false,
      viewedBy: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice (Admin) kicks Bob from the room!
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(groupId).update({
      memberUids: [ALICE_UID, CHARLIE_UID],
      memberNames: { [ALICE_UID]: "Alice", [CHARLIE_UID]: "Charlie" },
      memberTags: { [ALICE_UID]: "Admin", [CHARLIE_UID]: "Member" },
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Bob is now kicked -> MUST be blocked from reading, listing, reacting, archiving, or consuming View-Once even though BOB_UID was in historical msg.memberUids!
  await assertFails(
    bobDb.collection("chat_rooms").doc(groupId).collection("messages").doc("msg_hist_1").get()
  );
  await assertFails(
    bobDb
      .collection("chat_rooms")
      .doc(groupId)
      .collection("messages")
      .where("memberUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    bobDb.collection("chat_rooms").doc(groupId).collection("messages").doc("msg_hist_1").update({
      reactions: { [BOB_UID]: "🔥" },
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.collection("chat_rooms").doc(groupId).collection("messages").doc("msg_once_kick").update({
      consumed: true,
      viewedBy: [BOB_UID],
      mediaBase64: "",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Charlie (still active member) CAN still read & react cleanly
  await assertSucceeds(
    charlieDb.collection("chat_rooms").doc(groupId).collection("messages").doc("msg_hist_1").get()
  );
});

test("Security Audit: Group Jam blocks kicked user rejoin, guest queue wipe, reaction UID spoofing, and map overwrite", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const code = "SEC999";
  const sessionId = `jam_${code}`;

  const hostTrack = {
    entryId: "e_host",
    trackId: "track_host",
    title: "Host Track",
    artist: "Artist A",
    album: "",
    durationMs: 200000,
    thumbnailUrl: "",
    addedByUid: ALICE_UID,
    addedByName: "Alice",
    addedAtMs: Date.now() - 4000,
  };

  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(sessionId).set({
      roomCode: code,
      name: "Hardened Jam",
      createdBy: ALICE_UID,
      hostUid: ALICE_UID,
      hostName: "Alice",
      active: true,
      guestsCanAdd: true,
      guestsCanControl: false,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      memberPhotos: {},
      invitedUids: [BOB_UID],
      kickedUids: [],
      currentTrackId: "track_host",
      currentTrackTitle: "Host Track",
      currentTrackArtist: "Artist A",
      currentTrackDurationMs: 200000,
      currentQueueIndex: 0,
      playing: true,
      positionMs: 0,
      playbackUpdatedAtMs: Date.now() - 3000,
      queue: [hostTrack],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob CANNOT overwrite Alice's display name while joining
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Spoofed Host", [BOB_UID]: "Bob" },
      memberPhotos: {},
      updatedAt: new Date(Date.now() - 2500),
    })
  );

  // Bob joins cleanly
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      memberPhotos: {},
      updatedAt: new Date(Date.now() - 2400),
    })
  );

  // Bob CANNOT wipe the queue (delete Host's track)
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      queue: [],
      updatedAt: new Date(Date.now() - 2200),
    })
  );

  // Bob CANNOT append a song forging Alice's addedByUid
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      queue: [hostTrack, { ...hostTrack, entryId: "e_spoof", addedByUid: ALICE_UID }],
      updatedAt: new Date(Date.now() - 2100),
    })
  );

  // Bob CANNOT spoof Alice's UID in reaction
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      lastReactionEmoji: "🔥",
      lastReactionBy: "Alice",
      lastReactionByUid: ALICE_UID,
      lastReactionAtMs: Date.now() - 2000,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Alice (Host) kicks Bob and records BOB_UID in kickedUids
  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(sessionId).update({
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      memberPhotos: {},
      invitedUids: [],
      kickedUids: [BOB_UID],
      updatedAt: new Date(Date.now() - 1500),
    })
  );

  // Kicked Bob CANNOT read or rejoin the Jam session
  await assertFails(bobDb.collection("jam_sessions").doc(sessionId).get());
  await assertFails(
    bobDb.collection("jam_sessions").doc(sessionId).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      memberPhotos: {},
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

// --- 19. Residual Security Gap Remediation Tests (Server-Side Backup Anti-Downgrade, Cloud Metadata Doc, Expression Limit Regression) ---

test("Residual Gap 3 & 4: Server-side backup anti-downgrade (encrypted->encrypted allowed, encrypted->plaintext rejected, plaintext->encrypted allowed) and chat_archive_meta isolation", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 6000);

  const encryptedChatBackup = {
    userId: ALICE_UID,
    backupType: "chat_archive",
    schemaVersion: 2,
    backupFormatVersion: "JHE2",
    payloadBase64: "SkhFMkFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUE=",
    sizeBytes: 1024,
    itemCount: 25,
    historyCount: 0,
    searchCount: 0,
    favoriteCount: 0,
    playlistCount: 0,
    photoGifCount: 4,
    voiceCount: 2,
    encrypted: true,
    createdAt: created,
    updatedAt: created,
  };

  const encryptedChatMeta = {
    userId: ALICE_UID,
    backupType: "chat_archive_meta",
    schemaVersion: 2,
    backupFormatVersion: "JHE2",
    sizeBytes: 1024,
    itemCount: 25,
    photoGifCount: 4,
    voiceCount: 2,
    encrypted: true,
    integrityVerified: true,
    createdAt: created,
    updatedAt: created,
  };

  const aliceArchiveRef = aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive");
  const aliceMetaRef = aliceDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive_meta");
  const bobArchiveRef = bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive");
  const bobMetaRef = bobDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive_meta");
  const unauthArchiveRef = unauthDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive");
  const unauthMetaRef = unauthDb.collection("users").doc(ALICE_UID).collection("backups").doc("chat_archive_meta");

  // 5. Unauthorized creation (unauthenticated and cross-user) MUST fail
  await assertFails(unauthArchiveRef.set(encryptedChatBackup));
  await assertFails(unauthMetaRef.set(encryptedChatMeta));
  await assertFails(bobArchiveRef.set({ ...encryptedChatBackup, userId: BOB_UID }));
  await assertFails(bobMetaRef.set({ ...encryptedChatMeta, userId: BOB_UID }));

  // Alice creates encrypted chat_archive & lightweight chat_archive_meta cleanly
  await assertSucceeds(aliceArchiveRef.set(encryptedChatBackup));
  await assertSucceeds(aliceMetaRef.set(encryptedChatMeta));

  // 1. Encrypted -> encrypted update: ALLOWED (both archive and metadata doc)
  await assertSucceeds(
    aliceArchiveRef.update({
      payloadBase64: "SkhFMkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkJCQkI=",
      sizeBytes: 2048,
      itemCount: 30,
      photoGifCount: 6,
      voiceCount: 3,
      encrypted: true,
      updatedAt: new Date(Date.now() - 4000),
    })
  );
  await assertSucceeds(
    aliceMetaRef.update({
      sizeBytes: 2048,
      itemCount: 30,
      photoGifCount: 6,
      voiceCount: 3,
      encrypted: true,
      updatedAt: new Date(Date.now() - 4000),
    })
  );

  // 2. Encrypted -> plaintext downgrade: REJECTED server-side (both archive and metadata doc)
  await assertFails(
    aliceArchiveRef.update({
      backupFormatVersion: "JHB1",
      payloadBase64: "SkhCMUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUE=",
      sizeBytes: 1500,
      itemCount: 30,
      encrypted: false,
      updatedAt: new Date(Date.now() - 3500),
    })
  );
  await assertFails(
    aliceMetaRef.update({
      backupFormatVersion: "JHB1",
      sizeBytes: 1500,
      encrypted: false,
      updatedAt: new Date(Date.now() - 3500),
    })
  );

  // 4. Another user's backup read/modification/deletion: REJECTED
  await assertFails(bobArchiveRef.get());
  await assertFails(bobMetaRef.get());
  await assertFails(
    bobArchiveRef.update({
      itemCount: 999,
      updatedAt: new Date(Date.now() - 3000),
    })
  );
  await assertFails(
    bobMetaRef.update({
      itemCount: 999,
      updatedAt: new Date(Date.now() - 3000),
    })
  );
  await assertFails(bobArchiveRef.delete());
  await assertFails(bobMetaRef.delete());
  await assertFails(unauthArchiveRef.delete());
  await assertFails(unauthMetaRef.delete());

  // 3. Plaintext -> encrypted upgrade: ALLOWED (tested via a fresh plaintext backup)
  await assertSucceeds(aliceArchiveRef.delete());
  await assertSucceeds(aliceMetaRef.delete());

  const plainBackup = {
    ...encryptedChatBackup,
    backupFormatVersion: "JHB1",
    encrypted: false,
  };
  const plainMeta = {
    ...encryptedChatMeta,
    backupFormatVersion: "JHB1",
    encrypted: false,
  };
  await assertSucceeds(aliceArchiveRef.set(plainBackup));
  await assertSucceeds(aliceMetaRef.set(plainMeta));

  // Upgrading plaintext -> encrypted succeeds cleanly
  await assertSucceeds(
    aliceArchiveRef.update({
      backupFormatVersion: "JHE2",
      encrypted: true,
      updatedAt: new Date(Date.now() - 2000),
    })
  );
  await assertSucceeds(
    aliceMetaRef.update({
      backupFormatVersion: "JHE2",
      encrypted: true,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Once upgraded to encrypted, subsequent downgrade back to plaintext is REJECTED
  await assertFails(
    aliceArchiveRef.update({
      backupFormatVersion: "JHB1",
      encrypted: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceMetaRef.update({
      backupFormatVersion: "JHB1",
      encrypted: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Ghost field & oversized count rejected on chat_archive_meta
  await assertFails(
    aliceMetaRef.update({
      photoGifCount: 60000,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceMetaRef.update({
      injectedField: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Residual Gap 2: Optimized chat_rooms & jam_sessions rules enforce all positive/negative paths cleanly without expression-limit errors", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = new Date(Date.now() - 8000);

  // --- Chat Room Positive & Negative Paths ---
  const communityId = "comm_opt_regression_01";
  await assertSucceeds(
    aliceDb.collection("chat_rooms").doc(communityId).set({
      groupChat: true,
      community: true,
      publicJoin: true,
      name: "Opt Community",
      description: "Initial desc",
      createdBy: ALICE_UID,
      adminUids: [ALICE_UID],
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      memberTags: { [ALICE_UID]: "Admin", [BOB_UID]: "Member" },
      onlyAdminsCanMessage: false,
      onlyAdminsCanEditInfo: true,
      membersCanInvite: true,
      lastMessageText: "Welcome",
      lastMessageType: "system",
      lastSenderId: ALICE_UID,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Positive: Charlie self-joins public community
  await assertSucceeds(
    charlieDb.collection("chat_rooms").doc(communityId).update({
      memberUids: [ALICE_UID, BOB_UID, CHARLIE_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob", [CHARLIE_UID]: "Charlie" },
      memberTags: { [ALICE_UID]: "Admin", [BOB_UID]: "Member", [CHARLIE_UID]: "New" },
      updatedAt: new Date(Date.now() - 6000),
    })
  );

  // Positive: Bob sends last-message preview bound to own UID
  await assertSucceeds(
    bobDb.collection("chat_rooms").doc(communityId).update({
      lastMessageText: "Hello!",
      lastMessageType: "text",
      lastSenderId: BOB_UID,
      updatedAt: new Date(Date.now() - 5500),
    })
  );

  // Negative: Bob cannot edit name/description when onlyAdminsCanEditInfo is true
  await assertFails(
    bobDb.collection("chat_rooms").doc(communityId).update({
      name: "Hijacked Name",
      updatedAt: new Date(Date.now() - 5000),
    })
  );

  // Negative: Bob cannot escalate himself into adminUids
  await assertFails(
    bobDb.collection("chat_rooms").doc(communityId).update({
      adminUids: [ALICE_UID, BOB_UID],
      updatedAt: new Date(Date.now() - 4500),
    })
  );

  // Negative: Bob cannot remove Charlie while leaving
  await assertFails(
    bobDb.collection("chat_rooms").doc(communityId).update({
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      memberTags: { [ALICE_UID]: "Admin" },
      updatedAt: new Date(Date.now() - 4000),
    })
  );

  // Positive: Charlie leaves cleanly removing only self
  await assertSucceeds(
    charlieDb.collection("chat_rooms").doc(communityId).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      memberTags: { [ALICE_UID]: "Admin", [BOB_UID]: "Member" },
      updatedAt: new Date(Date.now() - 3500),
    })
  );

  // --- Jam Session Positive & Negative Paths ---
  const jamId = "jam_OPT123";
  const hostTrack = {
    entryId: "e1",
    trackId: "t1",
    title: "Song 1",
    artist: "Artist 1",
    album: "",
    durationMs: 180000,
    thumbnailUrl: "",
    addedByUid: ALICE_UID,
    addedByName: "Alice",
    addedAtMs: Date.now() - 7000,
  };
  const bobTrack = {
    ...hostTrack,
    entryId: "e2",
    trackId: "t2",
    title: "Bob Song",
    addedByUid: BOB_UID,
    addedByName: "Bob",
  };

  await assertSucceeds(
    aliceDb.collection("jam_sessions").doc(jamId).set({
      roomCode: "OPT123",
      name: "Opt Jam",
      createdBy: ALICE_UID,
      hostUid: ALICE_UID,
      hostName: "Alice",
      active: true,
      guestsCanAdd: true,
      guestsCanControl: false,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      memberPhotos: {},
      invitedUids: [BOB_UID],
      kickedUids: [],
      currentTrackId: "t1",
      currentTrackTitle: "Song 1",
      currentTrackArtist: "Artist 1",
      currentTrackDurationMs: 180000,
      currentQueueIndex: 0,
      playing: true,
      positionMs: 1000,
      playbackUpdatedAtMs: Date.now() - 6000,
      queue: [hostTrack],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Positive: Bob self-joins the active Jam session
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(jamId).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      memberPhotos: {},
      updatedAt: new Date(Date.now() - 3200),
    })
  );

  // Positive: Bob appends own track
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(jamId).update({
      queue: [hostTrack, bobTrack],
      updatedAt: new Date(Date.now() - 3000),
    })
  );

  // Positive: Bob sends own reaction
  await assertSucceeds(
    bobDb.collection("jam_sessions").doc(jamId).update({
      lastReactionEmoji: "🎵",
      lastReactionBy: "Bob",
      lastReactionByUid: BOB_UID,
      lastReactionAtMs: Date.now() - 2500,
      updatedAt: new Date(Date.now() - 2500),
    })
  );

  // Negative: Bob cannot control playback when guestsCanControl is false
  await assertFails(
    bobDb.collection("jam_sessions").doc(jamId).update({
      playing: false,
      positionMs: 5000,
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Negative: Bob cannot hijack hostUid or end session
  await assertFails(
    bobDb.collection("jam_sessions").doc(jamId).update({
      hostUid: BOB_UID,
      active: false,
      updatedAt: new Date(Date.now() - 1800),
    })
  );

  // Negative: Non-member Charlie cannot edit queue or react
  await assertFails(
    charlieDb.collection("jam_sessions").doc(jamId).update({
      lastReactionEmoji: "🔥",
      lastReactionBy: "Charlie",
      lastReactionByUid: CHARLIE_UID,
      lastReactionAtMs: Date.now() - 1500,
      updatedAt: new Date(Date.now() - 1500),
    })
  );
});



