package com.daedong.dispatchsms.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.ContactsContract
import com.daedong.dispatchsms.core.PhoneFormat

/** 폰 주소록에서 고른 연락처 한 건. */
data class PickedContact(val name: String, val phone: String)

/**
 * 시스템 연락처 피커가 돌려준 주소에서 이름과 전화번호 한 건만 읽습니다.
 *
 * 사용자가 고른 한 건의 주소에만 임시 읽기 권한이 붙으므로,
 * `READ_CONTACTS` 권한을 상시로 요청하지 않습니다.
 */
fun readPickedContact(resolver: ContentResolver, uri: Uri): PickedContact? {
    val phoneProjection = arrayOf(
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Phone.NUMBER,
    )
    runCatching {
        resolver.query(uri, phoneProjection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getString(0).orEmpty().trim()
                val number = PhoneFormat.normalize(cursor.getString(1).orEmpty())
                if (number.isNotEmpty()) return PickedContact(name, number)
            }
        }
    }

    // 일부 기기는 전화번호 줄이 아니라 연락처 주소를 돌려줍니다. 그때만 한 번 더 확인합니다.
    val contactId = runCatching {
        resolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }.getOrNull() ?: return null

    var name = ""
    runCatching {
        resolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
            "${ContactsContract.Contacts._ID}=?",
            arrayOf(contactId.toString()),
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) name = cursor.getString(0).orEmpty().trim()
        }
    }

    runCatching {
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID}=?",
            arrayOf(contactId.toString()),
            "${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val number = PhoneFormat.normalize(cursor.getString(0).orEmpty())
                if (number.isNotEmpty()) return PickedContact(name, number)
            }
        }
    }

    return null
}
