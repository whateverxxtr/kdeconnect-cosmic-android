package com.cosmic.kdeconnect.core.plugins

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.cosmic.kdeconnect.core.network.ConnectedDevice
import com.cosmic.kdeconnect.core.network.CosmicNetworkEngine
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Rehber eşitleme eklentisi (`kdeconnect.contacts.request_all_uids_timestamps` ve
 * `kdeconnect.contacts.request_vcards_by_uid`).
 * Samsung/Android telefon rehberini temiz vCard 3.0 olarak COSMIC PC'ye aktarır.
 */
class ContactsPlugin(
    context: Context,
    private val engine: CosmicNetworkEngine,
) {
    private val appContext = context.applicationContext

    suspend fun handlePacket(
        device: ConnectedDevice,
        packet: NetworkPacket,
        reply: suspend (NetworkPacket) -> Boolean,
    ): Boolean {
        return when (packet.type) {
            "kdeconnect.contacts.request_all_uids_timestamps" -> {
                if (!hasContactsPermission()) {
                    engine.logExternal("Rehber isteği geldi (${device.deviceName}) ancak Kişiler izni yok.")
                    reply(ContactVCardCodec.buildUidsTimestampsPacket(emptyList()))
                    return true
                }
                val entries = withContext(Dispatchers.IO) { queryContactUidsAndTimestamps() }
                reply(ContactVCardCodec.buildUidsTimestampsPacket(entries))
                engine.logExternal("${device.deviceName} için ${entries.size} rehber kaydı listelendi.")
                true
            }
            "kdeconnect.contacts.request_vcards_by_uid" -> {
                if (!hasContactsPermission()) {
                    reply(ContactVCardCodec.buildVCardsResponsePacket(emptyMap()))
                    return true
                }
                val requestedUids = extractRequestedUids(packet)
                if (requestedUids.isEmpty()) {
                    reply(ContactVCardCodec.buildVCardsResponsePacket(emptyMap()))
                    return true
                }
                val vcards = withContext(Dispatchers.IO) { queryVCardsForUids(requestedUids) }
                reply(ContactVCardCodec.buildVCardsResponsePacket(vcards))
                true
            }
            else -> false
        }
    }

    fun resolveContactNameByNumber(phoneNumber: String): String? {
        if (!hasContactsPermission() || phoneNumber.isBlank()) return null
        return runCatching {
            val lookupUri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI
                .buildUpon()
                .appendPath(phoneNumber)
                .build()
            appContext.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.trim()?.takeIf { it.isNotEmpty() } else null
            }
        }.getOrNull()
    }

    private fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    private fun extractRequestedUids(packet: NetworkPacket): List<String> {
        val arr = packet.body["uids"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
    }

    private fun queryContactUidsAndTimestamps(): List<Pair<String, Long>> {
        val out = mutableListOf<Pair<String, Long>>()
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP,
        )
        val selection = "${ContactsContract.Contacts.HAS_PHONE_NUMBER} = 1"
        runCatching {
            appContext.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                projection,
                selection,
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
                val tsIdx = cursor.getColumnIndex(ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP)
                while (cursor.moveToNext()) {
                    if (idIdx < 0) continue
                    val uid = cursor.getString(idIdx)?.trim().orEmpty()
                    if (uid.isEmpty()) continue
                    val ts = if (tsIdx >= 0) cursor.getLong(tsIdx) else 0L
                    out.add(uid to ts)
                }
            }
        }
        return out
    }

    private fun queryVCardsForUids(uids: List<String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val idSet = uids.toSet()
        val namesByUid = HashMap<String, String>()
        val phonesByUid = HashMap<String, MutableList<Pair<String, String>>>()

        val placeholders = uids.joinToString(",") { "?" }
        val args = uids.toTypedArray()

        runCatching {
            appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE,
                ),
                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} IN ($placeholders)",
                args,
                null,
            )?.use { cursor ->
                val cidIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                while (cursor.moveToNext()) {
                    if (cidIdx < 0 || numIdx < 0) continue
                    val cid = cursor.getString(cidIdx)?.trim().orEmpty()
                    if (cid !in idSet) continue
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    if (number.isEmpty()) continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    if (name.isNotEmpty() && !namesByUid.containsKey(cid)) {
                        namesByUid[cid] = name
                    }
                    val phoneType = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    val label = when (phoneType) {
                        ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "HOME"
                        ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "WORK"
                        else -> "CELL"
                    }
                    phonesByUid.getOrPut(cid) { mutableListOf() }.add(label to number)
                }
            }
        }

        for (uid in uids) {
            val phones = phonesByUid[uid].orEmpty()
            if (phones.isEmpty()) continue
            val record = ContactRecord(
                uid = uid,
                displayName = namesByUid[uid].orEmpty().ifBlank { phones.first().second },
                lastUpdatedMs = 0L,
                phones = phones,
            )
            result[uid] = ContactVCardCodec.buildVCard30(record)
        }
        return result
    }
}
