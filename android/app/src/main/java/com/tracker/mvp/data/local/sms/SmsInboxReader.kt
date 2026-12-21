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
        shouldContinue: () -> Boolean = { true },
        onChunk: suspend (List<RawSms>) -> Unit
    ): Boolean {
        val projection = arrayOf(
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        val selection = "${Telephony.Sms.DATE} >= ?"
        val selectionArgs = arrayOf(sinceMillis.toString())
        val sortOrder = "${Telephony.Sms.DATE} ASC"

        val buffer = ArrayList<RawSms>(chunkSize)
        val cursor = context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            sortOrder
        ) ?: return false

        var completed = true
        cursor.use { c ->
            val addrIdx = c.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = c.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = c.getColumnIndexOrThrow(Telephony.Sms.DATE)

            while (c.moveToNext()) {
                if (!shouldContinue()) {
                    completed = false
                    break
                }
                val sender = c.getString(addrIdx).orEmpty()
                val body = c.getString(bodyIdx).orEmpty()
                val dateMs = c.getLong(dateIdx)
                if (sender.isNotBlank() && body.isNotBlank()) {
                    buffer.add(RawSms(sender = sender, body = body, receivedAtMillis = dateMs))
                }
                if (buffer.size >= chunkSize) {
                    onChunk(buffer.toList())
                    buffer.clear()
                    if (!shouldContinue()) {
                        completed = false
                        break
                    }
                }
            }
        }
        if (completed && buffer.isNotEmpty()) {
            if (!shouldContinue()) {
                completed = false
            } else {
                onChunk(buffer.toList())
            }
        }
        return completed
    }
}
