package com.phonepc.control;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

final class SecureHosts {
    private static final String ALIAS = "phonepc-host-tokens";
    private final SharedPreferences prefs;

    SecureHosts(Context context) { prefs = context.getSharedPreferences("hosts", Context.MODE_PRIVATE); }

    private SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey existing = (SecretKey) store.getKey(ALIAS, null);
        if (existing != null) return existing;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return generator.generateKey();
    }

    private String encrypt(String text) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] encrypted = cipher.doFinal(text.getBytes(StandardCharsets.UTF_8));
        byte[] payload = new byte[12 + encrypted.length];
        System.arraycopy(cipher.getIV(), 0, payload, 0, 12);
        System.arraycopy(encrypted, 0, payload, 12, encrypted.length);
        return Base64.encodeToString(payload, Base64.NO_WRAP);
    }

    private String decrypt(String text) throws Exception {
        byte[] payload = Base64.decode(text, Base64.NO_WRAP);
        if (payload.length < 29) throw new IllegalArgumentException("저장된 인증 정보가 손상되었습니다.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, payload, 0, 12));
        return new String(cipher.doFinal(payload, 12, payload.length - 12), StandardCharsets.UTF_8);
    }

    List<Host> load() throws Exception {
        JSONArray array = new JSONArray(prefs.getString("list", "[]"));
        List<Host> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject row = array.getJSONObject(i);
            result.add(new Host(row.getString("address"), row.getString("fingerprint"), row.getString("name"), decrypt(row.getString("token"))));
        }
        return result;
    }

    void save(List<Host> hosts) throws Exception {
        JSONArray array = new JSONArray();
        for (Host host : hosts) array.put(new JSONObject().put("address", host.address).put("fingerprint", host.fingerprint)
                .put("name", host.name).put("token", encrypt(host.token)));
        if (!prefs.edit().putString("list", array.toString()).commit()) throw new IllegalStateException("PC 저장에 실패했습니다.");
    }
}
