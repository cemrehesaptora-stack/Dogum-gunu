package com.iyiki.dogdun;

import android.content.ContentResolver;
import android.database.Cursor;
import android.provider.ContactsContract.CommonDataKinds.Event;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Data;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Rehberde doğum günü kayıtlı kişiler. */
class Contacts {
    private static final Pattern DATE = Pattern.compile("^(\\d{4}|-)-?(\\d{2})-?(\\d{2})");

    static JSONArray birthdays(ContentResolver resolver) throws JSONException {
        JSONArray result = new JSONArray();
        Set<String> seen = new HashSet<>();
        String[] columns = {Data.CONTACT_ID, Data.DISPLAY_NAME, Event.START_DATE};
        String where = Data.MIMETYPE + "=? AND " + Event.TYPE + "=?";
        String[] args = {Event.CONTENT_ITEM_TYPE, String.valueOf(Event.TYPE_BIRTHDAY)};
        try (Cursor c = resolver.query(Data.CONTENT_URI, columns, where, args, Data.DISPLAY_NAME)) {
            while (c != null && c.moveToNext()) {
                String name = c.getString(1), raw = c.getString(2);
                if (name == null || raw == null) continue;
                Matcher m = DATE.matcher(raw);
                if (!m.find()) continue;
                boolean noYear = m.group(1).equals("-");
                // Yılı bilinmeyenler artık yıl olan 2000 ile saklanır, yaş gösterilmez.
                String date = (noYear ? "2000" : m.group(1)) + "-" + m.group(2) + "-" + m.group(3);
                try {
                    LocalDate.parse(date);
                } catch (Exception e) {
                    continue;
                }
                if (!seen.add(name + "|" + date)) continue;
                result.put(new JSONObject().put("name", name).put("date", date)
                        .put("noYear", noYear).put("phone", phone(resolver, c.getString(0))));
            }
        }
        return result;
    }

    private static String phone(ContentResolver resolver, String id) {
        try (Cursor c = resolver.query(Phone.CONTENT_URI, new String[]{Phone.NUMBER},
                Phone.CONTACT_ID + "=?", new String[]{id}, Phone.IS_SUPER_PRIMARY + " DESC")) {
            return c != null && c.moveToFirst() && c.getString(0) != null ? c.getString(0) : "";
        }
    }
}
