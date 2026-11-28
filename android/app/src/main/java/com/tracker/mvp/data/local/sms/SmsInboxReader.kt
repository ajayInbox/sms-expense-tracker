package com.tracker.mvp.data.local.sms

import android.content.Context
import android.provider.Telephony
import com.tracker.parser.model.RawSms
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmsInboxReader @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun readChunks(
        sinceMillis: Long,
        chunkSize: Int = 200,
        onChunk: suspend (List<RawSms>) -> Unit
    ) {
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        val selection = "${Telephony.Sms.DATE} >= ?"
        val selectionArgs = arrayOf(sinceMillis.toString())
        val sortOrder = "${Telephony.Sms.DATE} ASC"

        val buffer = ArrayList<RawSms>(chunkSize)
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val addrIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)

            while (cursor.moveToNext()) {
                val sender = cursor.getString(addrIdx).orEmpty()
                val body = cursor.getString(bodyIdx).orEmpty()
                val dateMs = cursor.getLong(dateIdx)
                if (sender.isNotBlank() && body.isNotBlank()) {
                    buffer.add(RawSms(sender = sender, body = body, receivedAtMillis = dateMs))
                }
                if (buffer.size >= chunkSize) {
                    onChunk(buffer.toList())
                    buffer.clear()
                }
            }
        }
        if (buffer.isNotEmpty()) {
            onChunk(buffer.toList())
        }
    }
}
