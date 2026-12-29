package com.iyiki.dogdun;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.CancellationSignal;
import android.util.Log;
import android.webkit.WebView;
import android.widget.Toast;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Google ile giriş ve kişi listesinin Firestore yedeği: users/{uid}. */
class Account {
    private final Activity activity;
    private final WebView web;

    Account(Activity activity, WebView web) {
        this.activity = activity;
        this.web = web;
    }

    private static FirebaseUser user() {
        return FirebaseAuth.getInstance().getCurrentUser();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("dg", Context.MODE_PRIVATE);
    }

    private static DocumentReference doc(FirebaseUser u) {
        return FirebaseFirestore.getInstance().collection("users").document(u.getUid());
    }

    private static Map<String, Object> data(String people) {
        Map<String, Object> map = new HashMap<>();
        map.put("people", withoutPhotos(people));
        map.put("updated", System.currentTimeMillis());
        return map;
    }

    private static String withoutPhotos(String people) {
        try {
            JSONArray list = new JSONArray(people);
            for (int i = 0; i < list.length(); i++) list.getJSONObject(i).remove("photo");
            return list.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    String email() {
        FirebaseUser u = user();
        return u == null ? "" : String.valueOf(u.getEmail());
    }

    private static CollectionReference entries(FirebaseUser u) {
        return FirebaseFirestore.getInstance().collection("invites")
                .document(u.getUid()).collection("entries");
    }

    /** Yedek oluşmadan boş döner; web sayfası yalnız yedeği olan hesaba yazabilir. */
    String inviteLink() {
        FirebaseUser u = user();
        if (u == null || !u.getUid().equals(prefs(activity).getString("synced", ""))) return "";
        String name = u.getDisplayName() == null ? "" : u.getDisplayName().split(" ")[0];
        return "https://cemrehesaptora-stack.github.io/Dogum-gunu/?k=" + u.getUid()
                + "&n=" + Uri.encode(name);
    }

    private void fetchInvites() {
        FirebaseUser u = user();
        if (u == null) return;
        entries(u).limit(50).get(Source.SERVER)
                .addOnSuccessListener(found -> {
                    JSONArray list = new JSONArray();
                    try {
                        for (DocumentSnapshot d : found.getDocuments()) {
                            list.put(new JSONObject().put("id", d.getId())
                                    .put("name", d.getString("name"))
                                    .put("date", d.getString("date")));
                        }
                    } catch (JSONException e) {
                        Log.e("dg", "invites", e);
                    }
                    web.evaluateJavascript("window.invites && invites(" + list + ")", null);
                })
                .addOnFailureListener(e -> Log.e("dg", "invites", e));
    }

    void dropInvite(String id) {
        FirebaseUser u = user();
        if (u == null) return;
        entries(u).document(id).delete()
                .addOnFailureListener(e -> Log.e("dg", "invite", e));
    }

    /** Buluttaki liste bir kez okunup birleştirilmeden üzerine yazılmaz. */
    static void push(Context c) {
        FirebaseUser u = user();
        if (u == null || !u.getUid().equals(prefs(c).getString("synced", ""))) return;
        doc(u).set(data(prefs(c).getString("people", "[]")))
                .addOnFailureListener(e -> Log.e("dg", "backup", e));
    }

    void sync() {
        FirebaseUser u = user();
        if (u == null) return;
        if (u.getUid().equals(prefs(activity).getString("synced", ""))) {
            push(activity);
            fetchInvites();
            return;
        }
        doc(u).get(Source.SERVER)
                .addOnSuccessListener(snapshot -> {
                    try {
                        String cloud = snapshot.getString("people");
                        String merged = merge(prefs(activity).getString("people", "[]"),
                                cloud == null ? "[]" : cloud);
                        prefs(activity).edit().putString("people", merged)
                                .putString("synced", u.getUid()).apply();
                        push(activity);
                        web.evaluateJavascript("reload()", null);
                        Reminder.check(activity);
                        toast("Yedekleme açık");
                        fetchInvites();
                    } catch (JSONException e) {
                        Log.e("dg", "merge", e);
                        toast("Yedek okunamadı");
                    }
                })
                .addOnFailureListener(e -> {
                    Log.e("dg", "sync", e);
                    toast("Yedeğe ulaşılamadı, internetini kontrol et");
                });
    }

    private static String merge(String local, String cloud) throws JSONException {
        JSONArray result = new JSONArray(local);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < result.length(); i++) seen.add(key(result.getJSONObject(i)));
        JSONArray other = new JSONArray(cloud);
        for (int i = 0; i < other.length(); i++) {
            JSONObject p = other.getJSONObject(i);
            if (seen.add(key(p))) result.put(p);
        }
        return result.toString();
    }

    private static String key(JSONObject p) throws JSONException {
        return p.getString("name") + "|" + p.getString("date");
    }

    void signIn() {
        askGoogle(credential -> FirebaseAuth.getInstance().signInWithCredential(credential)
                .addOnSuccessListener(result -> {
                    refresh();
                    sync();
                })
                .addOnFailureListener(e -> {
                    Log.e("dg", "signin", e);
                    toast("Giriş yapılamadı");
                }));
    }

    void signOut() {
        FirebaseAuth.getInstance().signOut();
        prefs(activity).edit().remove("synced").apply();
        refresh();
    }

    /** Önce kimlik yeniden doğrulanır, sonra yedek ve hesap silinir. Telefondaki liste kalır. */
    void delete() {
        askGoogle(credential -> {
            FirebaseUser u = user();
            if (u == null) return;
            u.reauthenticate(credential)
                    .addOnSuccessListener(a -> {
                        prefs(activity).edit().remove("synced").apply();
                        entries(u).get().addOnSuccessListener(found -> {
                            for (DocumentSnapshot d : found.getDocuments()) d.getReference().delete();
                        });
                        doc(u).delete()
                                .addOnSuccessListener(b -> u.delete()
                                        .addOnSuccessListener(x -> {
                                            signOut();
                                            toast("Hesabın ve yedeğin silindi");
                                        })
                                        .addOnFailureListener(e -> toast("Yedek silindi, hesap silinemedi")))
                                .addOnFailureListener(e -> toast("Silinemedi, tekrar dene"));
                    })
                    .addOnFailureListener(e -> toast("Aynı Google hesabını seçmelisin"));
        });
    }

    private void askGoogle(Consumer<AuthCredential> next) {
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(new GetSignInWithGoogleOption.Builder(
                        activity.getString(R.string.default_web_client_id)).build())
                .build();
        CredentialManager.create(activity).getCredentialAsync(activity, request,
                new CancellationSignal(), activity::runOnUiThread,
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        Credential c = response.getCredential();
                        if (c instanceof CustomCredential && c.getType()
                                .equals(GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL)) {
                            String token = GoogleIdTokenCredential
                                    .createFrom(((CustomCredential) c).getData()).getIdToken();
                            next.accept(GoogleAuthProvider.getCredential(token, null));
                        } else {
                            toast("Google hesabı alınamadı");
                        }
                    }

                    @Override
                    public void onError(GetCredentialException e) {
                        Log.e("dg", "credential", e);
                        if (!(e instanceof GetCredentialCancellationException)) {
                            toast("Giriş açılamadı: " + e.getMessage());
                        }
                    }
                });
    }

    private void refresh() {
        web.evaluateJavascript("account()", null);
    }

    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
    }
}
