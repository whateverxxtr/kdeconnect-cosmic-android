package com.cosmic.kdeconnect

import com.cosmic.kdeconnect.core.plugins.ContactRecord
import com.cosmic.kdeconnect.core.plugins.ContactVCardCodec
import com.cosmic.kdeconnect.core.plugins.SmsAndTelephonyCodec
import com.cosmic.kdeconnect.core.plugins.SmsAttachmentMeta
import com.cosmic.kdeconnect.core.plugins.SmsWireMessage
import com.cosmic.kdeconnect.core.protocol.NetworkPacket
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage5PluginsCodecTest {
    @Test
    fun contactVCardAndPacketsMatchPcSchema() {
        val rec = ContactRecord(
            uid = "42",
            displayName = "Ahmet; Yılmaz",
            lastUpdatedMs = 1760000123L,
            phones = listOf(
                "CELL" to "+90 555 123 45 67",
                "HOME" to "+90 555 123 45 67", // duplicate should be deduped
                "WORK" to "0212 555 00 11",
            ),
        )
        val vcard = ContactVCardCodec.buildVCard30(rec)
        assertTrue(vcard.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\n"))
        assertTrue(vcard.contains("UID:42\r\n"))
        assertTrue(vcard.contains("FN:Ahmet\\; Yılmaz\r\n"))
        assertTrue(vcard.contains("TEL;TYPE=CELL:+90 555 123 45 67\r\n"))
        assertTrue(vcard.contains("TEL;TYPE=WORK:0212 555 00 11\r\n"))
        assertTrue(vcard.endsWith("END:VCARD\r\n"))

        val uidsPkt = ContactVCardCodec.buildUidsTimestampsPacket(listOf("42" to 1760000123L, "99" to 1760000500L))
        val uidsDecoded = NetworkPacket.parseLine(uidsPkt.toWire())!!
        assertEquals("kdeconnect.contacts.response_uids_timestamps", uidsDecoded.type)
        assertEquals(1760000123L, uidsDecoded.bodyLong("42"))
        val uidsArr = uidsDecoded.body["uids"] as JsonArray
        assertEquals(2, uidsArr.size)

        val vcPkt = ContactVCardCodec.buildVCardsResponsePacket(mapOf("42" to vcard))
        val vcDecoded = NetworkPacket.parseLine(vcPkt.toWire())!!
        assertEquals("kdeconnect.contacts.response_vcards", vcDecoded.type)
        assertEquals(vcard, vcDecoded.bodyString("42"))
    }

    @Test
    fun smsAndTelephonyPacketsMatchPcSchema() {
        val smsMsg = SmsWireMessage(
            id = 101L,
            threadId = 7L,
            addresses = listOf("+905551112233"),
            body = "Dogrulama kodunuz: 482910",
            dateMs = 1760000999000L,
            type = 1,
            attachments = listOf(
                SmsAttachmentMeta(partId = 55L, mimeType = "image/jpeg", uniqueIdentifier = "55"),
            ),
        )
        val pkt = SmsAndTelephonyCodec.buildSmsMessagesPacket(listOf(smsMsg))
        val decoded = NetworkPacket.parseLine(pkt.toWire())!!
        assertEquals("kdeconnect.sms.messages", decoded.type)
        val arr = decoded.body["messages"] as JsonArray
        assertEquals(1, arr.size)
        val first = arr[0] as JsonObject
        assertEquals("Dogrulama kodunuz: 482910", (first["body"] as JsonPrimitive).content)
        assertEquals(1, (first["type"] as JsonPrimitive).intOrNull)
        val atts = first["attachments"] as JsonArray
        assertEquals(1, atts.size)

        // Extract target phone from v2 addresses array
        val smsReq = NetworkPacket(
            type = "kdeconnect.sms.request",
            body = buildJsonObject {
                put("sendSms", true)
                put("addresses", buildJsonArray { add(buildJsonObject { put("address", "+905321234567") }) })
                put("messageBody", "Selam!")
            },
        )
        assertEquals("+905321234567", SmsAndTelephonyCodec.extractTargetPhoneNumber(smsReq))

        val attPkt = SmsAndTelephonyCodec.buildSmsAttachmentPacket("mms_ek_55.jpg", 8192L, 1742)
        val attDecoded = NetworkPacket.parseLine(attPkt.toWire())!!
        assertEquals("kdeconnect.sms.attachment_file", attDecoded.type)
        assertEquals(1742, attDecoded.payloadTransferPort())
        assertEquals(8192L, attDecoded.payloadSize)

        val ringPkt = SmsAndTelephonyCodec.buildTelephonyPacket(
            event = "ringing",
            phoneNumber = "+905551112233",
            contactName = "Ali",
        )
        val ringDecoded = NetworkPacket.parseLine(ringPkt.toWire())!!
        assertEquals("kdeconnect.telephony", ringDecoded.type)
        assertEquals("ringing", ringDecoded.bodyString("event"))
        assertEquals("Ali", ringDecoded.bodyString("contactName"))

        val endPkt = SmsAndTelephonyCodec.buildTelephonyPacket(event = "talking", isCancel = true)
        val endDecoded = NetworkPacket.parseLine(endPkt.toWire())!!
        assertNotNull(endDecoded.bodyBool("isCancel"))
        assertEquals(true, endDecoded.bodyBool("isCancel"))
    }
}
