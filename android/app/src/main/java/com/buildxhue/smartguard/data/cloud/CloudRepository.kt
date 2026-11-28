package com.buildxhue.smartguard.data.cloud

import android.content.Context
import com.buildxhue.smartguard.BuildConfig
import com.buildxhue.smartguard.core.analytics.ReadingRow
import com.buildxhue.smartguard.core.protocol.ParseResult
import com.buildxhue.smartguard.core.protocol.TelemetryPacket
import com.buildxhue.smartguard.core.remote.AckParser
import com.buildxhue.smartguard.core.remote.CommandAck
import com.buildxhue.smartguard.core.remote.Heartbeat
import com.buildxhue.smartguard.core.remote.HistoryMapper
import com.buildxhue.smartguard.core.remote.JsonMapper
import com.buildxhue.smartguard.core.remote.NotificationItem
import com.buildxhue.smartguard.core.remote.RemoteCommand
import com.buildxhue.smartguard.core.wifi.WifiJsonParser
import com.buildxhue.smartguard.notify.tokenKey
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.JsonObject
import java.security.SecureRandom

data class AuthUser(val uid: String, val email: String?, val emailVerified: Boolean, val displayName: String?)

data class DeviceSummary(
    val id: String,
    val name: String,
    val location: String,
    val owner: String?,
    val myRole: String,
    val members: Map<String, String>,
    val statusOnline: Boolean?,
    val lastHeartbeat: Long?,
    val intervalS: Int?,
    val rssi: Int?,
    val firmware: String?,
    val uptime: Long?,
    val latest: TelemetryPacket?,
    val latestServerTs: Long?,
    val latestParseError: String?,
    val config: Map<String, Long>,
    val configRevision: Long?,
) {
    fun isOnline(nowServerMs: Long) = Heartbeat.isOnline(statusOnline, lastHeartbeat, intervalS, nowServerMs)
    val isOwner get() = myRole == "owner"
}

data class CloudAlert(val id: String, val type: String, val severity: Int, val ts: Long, val smokeRaw: Int?, val waterPct: Int?, val temperature: Double?, val humidity: Double?)

/** Firebase Auth + Realtime Database + FCM. All methods degrade gracefully when Firebase is not configured. */
@OptIn(ExperimentalCoroutinesApi::class)
class CloudRepository(private val context: Context, private val scope: CoroutineScope) {

    val available: Boolean = BuildConfig.HAS_FIREBASE_CONFIG && runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    private val auth: FirebaseAuth? = if (available) FirebaseAuth.getInstance() else null
    private val db: FirebaseDatabase? = if (available) FirebaseDatabase.getInstance() else null
    private val root: DatabaseReference? get() = db?.reference

    private val _user = MutableStateFlow(auth?.currentUser?.toAuthUser())
    val user: StateFlow<AuthUser?> = _user.asStateFlow()
    private val _serverOffset = MutableStateFlow(0L)
    /** Server clock = System.currentTimeMillis() + offset (corrects a wrong phone clock). */
    val serverOffsetMs: StateFlow<Long> = _serverOffset.asStateFlow()
    private val _connected = MutableStateFlow(false)
    /** Whether the phone currently has a live connection to Firebase (.info/connected). */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private fun com.google.firebase.auth.FirebaseUser.toAuthUser() = AuthUser(uid, email, isEmailVerified, displayName)

    fun start() {
        if (!available) return
        runCatching { db?.setPersistenceEnabled(true) }  // offline cache of last known state
        auth?.addAuthStateListener { a ->
            _user.value = a.currentUser?.toAuthUser()
            if (a.currentUser != null) scope.launch { runCatching { registerFcmToken(null) } }
        }
        db?.getReference(".info/serverTimeOffset")?.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) { _serverOffset.value = (s.value as? Number)?.toLong() ?: 0L }
            override fun onCancelled(e: DatabaseError) {}
        })
        db?.getReference(".info/connected")?.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) { _connected.value = s.getValue(Boolean::class.java) == true }
            override fun onCancelled(e: DatabaseError) {}
        })
    }

    fun serverNow(): Long = System.currentTimeMillis() + _serverOffset.value

    // ------------------------------------------------------------------ authentication
    private fun requireAuth() = auth ?: error("Cloud is not configured in this build")

    suspend fun signUp(email: String, password: String, name: String) {
        val a = requireAuth()
        val res = a.createUserWithEmailAndPassword(email.trim(), password).await()
        val u = res.user ?: error("Sign-up failed")
        u.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build()).await()
        u.sendEmailVerification().await()
        root?.child("users/${u.uid}")?.setValue(mapOf("displayName" to name.trim(), "email" to u.email, "createdAt" to System.currentTimeMillis()))?.await()
        _user.value = u.toAuthUser()
    }

    suspend fun signIn(email: String, password: String) {
        val u = requireAuth().signInWithEmailAndPassword(email.trim(), password).await().user
        _user.value = u?.toAuthUser()
    }

    suspend fun sendPasswordReset(email: String) { requireAuth().sendPasswordResetEmail(email.trim()).await() }
    suspend fun resendVerification() { requireAuth().currentUser?.sendEmailVerification()?.await() }

    /** Reloads the user and forces a fresh ID token so `email_verified` reaches the security rules. */
    suspend fun refreshUser(): AuthUser? {
        val u = requireAuth().currentUser ?: return null
        u.reload().await()
        u.getIdToken(true).await()
        return u.toAuthUser().also { _user.value = it }
    }

    suspend fun updateDisplayName(name: String) {
        val u = requireAuth().currentUser ?: return
        u.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build()).await()
        root?.child("users/${u.uid}/displayName")?.setValue(name.trim())?.await()
        _user.value = u.toAuthUser()
    }

    suspend fun setLanguage(lang: String) {
        val uid = auth?.currentUser?.uid ?: return
        runCatching { root?.child("users/$uid/language")?.setValue(lang)?.await() }
    }

    suspend fun signOut() {
        val uid = auth?.currentUser?.uid
        // Remove this phone's push token so a signed-out device stops receiving alerts.
        if (uid != null) runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            root?.child("fcmTokens/$uid/${tokenKey(token)}")?.removeValue()?.await()
            FirebaseMessaging.getInstance().deleteToken().await()
        }
        auth?.signOut()
        _user.value = null
    }

    suspend fun deleteAccount() {
        val u = requireAuth().currentUser ?: return
        runCatching { root?.child("users/${u.uid}")?.removeValue()?.await() }
        runCatching { root?.child("fcmTokens/${u.uid}")?.removeValue()?.await() }
        u.delete().await()  // may require recent sign-in (FirebaseAuthRecentLoginRequiredException)
        _user.value = null
    }

    suspend fun registerFcmToken(token: String?) {
        val uid = auth?.currentUser?.uid ?: return
        val t = token ?: FirebaseMessaging.getInstance().token.await()
        root?.child("fcmTokens/$uid/${tokenKey(t)}")?.setValue(mapOf("token" to t, "platform" to "android", "updatedAt" to ServerValue.TIMESTAMP))?.await()
    }

    suspend fun saveNotificationPrefs(prefs: Map<String, Boolean>) {
        val uid = auth?.currentUser?.uid ?: return
        root?.child("notificationPrefs/$uid")?.setValue(prefs)?.await()
    }

    // ------------------------------------------------------------------ flows
    private fun Query.values(): Flow<DataSnapshot> = callbackFlow {
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) { trySend(s) }
            override fun onCancelled(e: DatabaseError) { close(e.toException()) }
        }
        addValueEventListener(l)
        awaitClose { removeEventListener(l) }
    }

    fun devices(): Flow<List<DeviceSummary>> {
        val r = root ?: return flowOf(emptyList())
        return user.flatMapLatest { u ->
            if (u == null) flowOf(emptyList())
            else r.child("userDevices/${u.uid}").values().map { s -> s.children.mapNotNull { it.key } }
                .catch { emit(emptyList()) }
                .flatMapLatest { ids ->
                    if (ids.isEmpty()) flowOf(emptyList())
                    else combine(ids.map { id -> device(id) }) { arr -> arr.filterNotNull().sortedBy { it.name.lowercase() } }
                }
        }
    }

    fun device(id: String): Flow<DeviceSummary?> {
        val r = root ?: return flowOf(null)
        val uid = auth?.currentUser?.uid ?: return flowOf(null)
        return r.child("devices/$id").values().map { s -> parseDevice(id, uid, s.value as? Map<*, *>) }.catch { emit(null) }
    }

    private fun parseDevice(id: String, uid: String, m: Map<*, *>?): DeviceSummary? {
        if (m == null) return null
        val meta = m["meta"] as? Map<*, *> ?: emptyMap<String, Any>()
        val members = (m["members"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value.toString() } ?: emptyMap()
        val status = m["status"] as? Map<*, *> ?: emptyMap<String, Any>()
        val latestMap = (m["telemetry"] as? Map<*, *>)?.get("latest") as? Map<*, *>
        var parseError: String? = null
        val latest = latestMap?.let {
            when (val r = WifiJsonParser.parseObject(JsonMapper.fromAny(it) as JsonObject)) {
                is ParseResult.Success -> r.packet
                is ParseResult.Failure -> { parseError = "${r.error}: ${r.detail}"; null }
            }
        }
        val cfg = ((m["config"] as? Map<*, *>)?.get("actual") as? Map<*, *>)
            ?.entries?.mapNotNull { e -> (e.value as? Number)?.let { e.key.toString() to it.toLong() } }?.toMap() ?: emptyMap()
        return DeviceSummary(
            id = id, name = meta["name"] as? String ?: id, location = meta["location"] as? String ?: "",
            owner = meta["owner"] as? String, myRole = members[uid] ?: "viewer", members = members,
            statusOnline = status["online"] as? Boolean, lastHeartbeat = (status["lastHeartbeat"] as? Number)?.toLong(),
            intervalS = (status["intervalS"] as? Number)?.toInt(), rssi = (status["rssi"] as? Number)?.toInt(),
            firmware = status["fw"] as? String, uptime = (status["uptime"] as? Number)?.toLong(),
            latest = latest, latestServerTs = (latestMap?.get("serverTs") as? Number)?.toLong(), latestParseError = parseError,
            config = cfg - "updatedAt" - "revision", configRevision = cfg["revision"],
        )
    }

    fun alerts(deviceId: String, limit: Int = 200): Flow<List<CloudAlert>> {
        val r = root ?: return flowOf(emptyList())
        return r.child("alerts/$deviceId").orderByChild("ts").limitToLast(limit).values().map { s ->
            s.children.mapNotNull { c ->
                val v = c.value as? Map<*, *> ?: return@mapNotNull null
                CloudAlert(c.key ?: "", v["type"] as? String ?: "?", (v["severity"] as? Number)?.toInt() ?: 0,
                    (v["ts"] as? Number)?.toLong() ?: 0, (v["smokeRaw"] as? Number)?.toInt(), (v["waterPct"] as? Number)?.toInt(),
                    (v["temperature"] as? Number)?.toDouble(), (v["humidity"] as? Number)?.toDouble())
            }.sortedByDescending { it.ts }
        }.catch { emit(emptyList()) }
    }

    fun notifications(): Flow<List<NotificationItem>> {
        val r = root ?: return flowOf(emptyList())
        return user.flatMapLatest { u ->
            if (u == null) flowOf(emptyList())
            else r.child("notifications/${u.uid}").orderByChild("ts").limitToLast(300).values().map { s ->
                s.children.mapNotNull { c -> (c.value as? Map<*, *>)?.let { NotificationItem.from(c.key ?: "", it) } }.sortedByDescending { it.ts }
            }.catch { emit(emptyList()) }
        }
    }

    suspend fun markRead(id: String) { val uid = auth?.currentUser?.uid ?: return; root?.child("notifications/$uid/$id/read")?.setValue(true)?.await() }
    suspend fun deleteNotification(id: String) { val uid = auth?.currentUser?.uid ?: return; root?.child("notifications/$uid/$id")?.removeValue()?.await() }

    fun acks(deviceId: String): Flow<Map<String, CommandAck>> {
        val r = root ?: return flowOf(emptyMap())
        return r.child("acks/$deviceId").limitToLast(50).values().map { s ->
            s.children.mapNotNull { c ->
                val m = c.value as? Map<*, *> ?: return@mapNotNull null
                AckParser.parse(c.key ?: "", JsonMapper.fromAny(m) as JsonObject)?.let { (c.key ?: "") to it }
            }.toMap()
        }.catch { emit(emptyMap()) }
    }

    /** Loads cloud history for [from, to] from the day buckets (d0..d29). */
    suspend fun history(deviceId: String, from: Long, to: Long): List<ReadingRow> {
        val r = root ?: return emptyList()
        val days = (from / 86_400_000L..to / 86_400_000L).toList().takeLast(30)
        val out = ArrayList<ReadingRow>()
        for (d in days) {
            val snap = r.child("telemetryHistory/$deviceId/d${d % 30}").orderByChild("t").startAt(from.toDouble()).endAt(to.toDouble()).get().await()
            snap.children.forEach { c -> (c.value as? Map<*, *>)?.let(HistoryMapper::toRow)?.let(out::add) }
        }
        return out.filter { it.timestampMs in from..to }.sortedBy { it.timestampMs }
    }

    // ------------------------------------------------------------------ commands
    /** Sends a remote command (owner only). Includes the per-user rate-limit stamp and an audit entry. */
    suspend fun sendCommand(cmd: RemoteCommand) {
        val r = root ?: error("Cloud not configured")
        val uid = auth?.currentUser?.uid ?: error("Not signed in")
        val withBy = cmd.copy(by = uid)
        val auditKey = r.child("audit/${cmd.deviceId}").push().key ?: error("key")
        r.updateChildren(mapOf(
            "commands/${cmd.deviceId}/${cmd.id}" to withBy.toFirebaseMap(),
            "rateLimits/$uid/lastCommand" to ServerValue.TIMESTAMP,
            "audit/${cmd.deviceId}/$auditKey" to mapOf("by" to uid, "action" to "send:${cmd.type.wire}", "at" to ServerValue.TIMESTAMP),
        )).await()
    }

    // ------------------------------------------------------------------ device management
    /** Claims an unclaimed device with the one-time code received over authenticated BLE. */
    suspend fun claimDevice(deviceId: String, claimCode: String, name: String, location: String) {
        val r = root ?: error("Cloud not configured")
        val uid = auth?.currentUser?.uid ?: error("Not signed in")
        r.updateChildren(mapOf(
            "claimAttempts/$deviceId/$uid" to claimCode,
            "devices/$deviceId/meta" to mapOf("owner" to uid, "name" to name.trim().take(40), "location" to location.trim().take(40), "registeredAt" to ServerValue.TIMESTAMP),
            "devices/$deviceId/members/$uid" to "owner",
            "userDevices/$uid/$deviceId" to "owner",
        )).await()
    }

    suspend fun rename(deviceId: String, name: String, location: String) {
        root?.child("devices/$deviceId/meta")?.updateChildren(mapOf("name" to name.trim().take(40), "location" to location.trim().take(40)))?.await()
    }

    suspend fun createInvite(deviceId: String): String {
        val r = root ?: error("Cloud not configured")
        val uid = auth?.currentUser?.uid ?: error("Not signed in")
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = SecureRandom()
        val code = (1..12).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        r.child("shareInvites/$deviceId/$code").setValue(mapOf("role" to "viewer", "createdBy" to uid, "expiresAt" to serverNow() + 24 * 3_600_000L)).await()
        return code
    }

    suspend fun acceptInvite(deviceId: String, code: String) {
        val r = root ?: error("Cloud not configured")
        val uid = auth?.currentUser?.uid ?: error("Not signed in")
        r.updateChildren(mapOf(
            "devices/$deviceId/members/$uid" to "viewer",
            "devices/$deviceId/inviteUse/$uid" to code.trim().uppercase(),
            "userDevices/$uid/$deviceId" to "viewer",
        )).await()
    }

    suspend fun removeMember(deviceId: String, memberUid: String) {
        root?.updateChildren(mapOf<String, Any?>("devices/$deviceId/members/$memberUid" to null, "userDevices/$memberUid/$deviceId" to null))?.await()
    }

    suspend fun transferOwnership(deviceId: String, toUid: String) {
        val uid = auth?.currentUser?.uid ?: error("Not signed in")
        root?.updateChildren(mapOf(
            "devices/$deviceId/meta/owner" to toUid,
            "devices/$deviceId/members/$toUid" to "owner",
            "devices/$deviceId/members/$uid" to "viewer",
            "userDevices/$uid/$deviceId" to "viewer",
        ))?.await()
    }

    suspend fun leaveDevice(deviceId: String) {
        val uid = auth?.currentUser?.uid ?: return
        root?.updateChildren(mapOf<String, Any?>("devices/$deviceId/members/$uid" to null, "userDevices/$uid/$deviceId" to null))?.await()
    }

    /** Owner removes the device: cloud data is deleted and the device rotates its claim code. */
    suspend fun removeDevice(deviceId: String) {
        val r = root ?: return
        val uid = auth?.currentUser?.uid ?: return
        runCatching { r.child("alerts/$deviceId").removeValue().await() }
        runCatching { r.child("telemetryHistory/$deviceId").removeValue().await() }
        r.child("devices/$deviceId").removeValue().await()
        r.child("userDevices/$uid/$deviceId").removeValue().await()
    }
}
