package com.nexaplay.video;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Environment;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.security.Key;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public class VaultManager {
    private static final String PREF = "nexa_vault_prefs", KEY_ALIAS = "NexaPlayVaultAESGCMv2";
    private static final byte[] MAGIC_V4 = new byte[]{'N', 'X', 'V', '4'};
    private static final byte[] MAGIC_V3 = new byte[]{'N', 'X', 'V', '3'};
    private static final byte[] MAGIC_H2 = new byte[]{'N', 'X', 'H', '2'};
    private static final int HEADER_ENC_BYTES = 65536; // 64 KB instant lock/unlock
    private final Context context;
    private final SharedPreferences prefs;

    public VaultManager(Context ctx) {
        context = ctx.getApplicationContext();
        prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public boolean hasPin() { return prefs.contains("pin_hash"); }

    public void setPin(String pin) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        prefs.edit().putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("pin_hash", hashPin(pin, salt)).apply();
        getOrCreateGcmKey();
    }

    public boolean verifyPin(String pin) {
        String s = prefs.getString("pin_salt", null);
        if (s != null) {
            try {
                return MessageDigest.isEqual(
                        prefs.getString("pin_hash", "").getBytes("UTF-8"),
                        hashPin(pin, Base64.decode(s, Base64.NO_WRAP)).getBytes("UTF-8"));
            } catch (Exception ignored) { return false; }
        }
        boolean leg = prefs.getString("pin_hash", "").equals(sha256(pin));
        if (leg) setPin(pin);
        return leg;
    }

    private String hashPin(String pin, byte[] salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, 65536, 256);
            byte[] out = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            spec.clearPassword();
            return Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Exception e) { return sha256(pin); }
    }

    private String sha256(String in) {
        try {
            byte[] b = MessageDigest.getInstance("SHA-256").digest(in.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    private SecretKey getOrCreateGcmKey() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            Key k = ks.getKey(KEY_ALIAS, null);
            if (k instanceof SecretKey) return (SecretKey) k;
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            return kg.generateKey();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private SecretKey getFastMasterKey() {
        String b64 = prefs.getString("fast_ctr_key", null);
        if (b64 == null) {
            byte[] k = new byte[32];
            new SecureRandom().nextBytes(k);
            b64 = Base64.encodeToString(k, Base64.NO_WRAP);
            prefs.edit().putString("fast_ctr_key", b64).apply();
            return new SecretKeySpec(k, "AES");
        }
        return new SecretKeySpec(Base64.decode(b64, Base64.NO_WRAP), "AES");
    }

    private File getVaultDir() {
        File d = new File(context.getFilesDir(), "vault");
        if (!d.exists()) { d.mkdirs(); try { new File(d, ".nomedia").createNewFile(); } catch (Exception ignored) {} }
        return d;
    }

    private File getPublicVaultDir() {
        // Legacy read/restore lookup only (new files are stored exclusively in app-private filesDir/vault)
        return new File(Environment.getExternalStorageDirectory(), ".NexaVault");
    }

    public boolean encryptIntoVault(VideoItem item) {
        if (item == null || item.path == null || item.path.startsWith("content://")) return false;
        File src = new File(item.path);
        if (!src.isFile()) return false;
        boolean ok = encryptFastHeaderContainer(item, src, true);
        if (ok) {
            MediaScannerConnection.scanFile(context, new String[]{item.path}, null, null);
        }
        return ok;
    }

    public boolean encryptImportedFile(VideoItem item, File srcCopy) {
        return encryptFastHeaderContainer(item, srcCopy, false);
    }

    private boolean encryptFastHeaderContainer(VideoItem item, File src, boolean deleteSrc) {
        if (src == null || !src.isFile()) return false;
        String encName = "v_" + UUID.randomUUID().toString().replace("-", "") + ".nexa";
        File dst = new File(getVaultDir(), encName);
        try {
            long totalLen = src.length();
            int hdrLen = (int) Math.min(totalLen, HEADER_ENC_BYTES);
            byte[] plainHdr = new byte[hdrLen];
            try (FileInputStream fis = new FileInputStream(src)) {
                int read = 0;
                while (read < hdrLen) {
                    int n = fis.read(plainHdr, read, hdrLen - read);
                    if (n < 0) break;
                    read += n;
                }
                hdrLen = read;
            }
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, getOrCreateGcmKey());
            byte[] iv = c.getIV();
            byte[] encHdr = c.doFinal(plainHdr, 0, hdrLen);

            try (DataOutputStream dos = new DataOutputStream(new FileOutputStream(dst))) {
                dos.write(MAGIC_H2);
                dos.writeInt(hdrLen);
                dos.writeByte(iv.length);
                dos.write(iv);
                dos.writeInt(encHdr.length);
                dos.write(encHdr);
                dos.flush();
            }
            if (totalLen > hdrLen) {
                try (FileChannel inCh = new FileInputStream(src).getChannel();
                     FileChannel outCh = new FileOutputStream(dst, true).getChannel()) {
                    transferAll(inCh, hdrLen, totalLen - hdrLen, outCh);
                }
            }
            saveMeta(item, encName);
            if (deleteSrc) src.delete();
            return true;
        } catch (Exception e) {
            dst.delete();
            return false;
        }
    }

    private static void transferAll(FileChannel src, long pos, long count, FileChannel dst) throws Exception {
        long transferred = 0L;
        while (transferred < count) {
            long n = src.transferTo(pos + transferred, count - transferred, dst);
            if (n <= 0) break;
            transferred += n;
        }
    }

    public VaultCipherDataSource.StreamReader openStreamReader(String vaultFileName) {
        if (vaultFileName == null || vaultFileName.isEmpty()) return null;
        try {
            File pub = new File(getPublicVaultDir(), vaultFileName);
            File hdr = new File(getVaultDir(), vaultFileName + ".hdr");
            if (pub.isFile() && hdr.isFile()) {
                try (DataInputStream dis = new DataInputStream(new FileInputStream(hdr))) {
                    byte[] m = new byte[4];
                    dis.readFully(m);
                    if (Arrays.equals(m, MAGIC_V4)) {
                        int hdrLen = dis.readInt(), ivLen = dis.readUnsignedByte();
                        byte[] iv = new byte[ivLen];
                        dis.readFully(iv);
                        int encLen = dis.readInt();
                        byte[] enc = new byte[encLen];
                        dis.readFully(enc);
                        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                        c.init(Cipher.DECRYPT_MODE, getOrCreateGcmKey(), new GCMParameterSpec(128, iv));
                        byte[] plain = c.doFinal(enc);
                        byte[] exactHdr = plain.length == hdrLen ? plain : Arrays.copyOf(plain, Math.min(plain.length, hdrLen));
                        long tailLen = Math.max(0L, pub.length() - exactHdr.length);
                        return new VaultCipherDataSource.HeaderSplitReader(exactHdr, pub, exactHdr.length, tailLen);
                    }
                }
            }

            File src = new File(getVaultDir(), vaultFileName);
            if (!src.isFile()) return null;
            try (FileInputStream fis = new FileInputStream(src)) {
                byte[] magic = new byte[4];
                if (fis.read(magic) != 4) return null;
                if (Arrays.equals(magic, MAGIC_H2)) {
                    DataInputStream dis = new DataInputStream(fis);
                    int plainHdrLen = dis.readInt();
                    int ivLen = dis.readUnsignedByte();
                    byte[] iv = new byte[ivLen];
                    dis.readFully(iv);
                    int encLen = dis.readInt();
                    byte[] enc = new byte[encLen];
                    dis.readFully(enc);
                    long dataOffset = 4L + 4L + 1L + ivLen + 4L + encLen;
                    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                    c.init(Cipher.DECRYPT_MODE, getOrCreateGcmKey(), new GCMParameterSpec(128, iv));
                    byte[] plainHdr = c.doFinal(enc);
                    byte[] exactHdr = plainHdr.length == plainHdrLen
                            ? plainHdr : Arrays.copyOf(plainHdr, Math.min(plainHdr.length, plainHdrLen));
                    long tailLen = Math.max(0L, src.length() - dataOffset);
                    return new VaultCipherDataSource.HeaderSplitReader(exactHdr, src, dataOffset, tailLen);
                } else if (Arrays.equals(magic, new byte[]{'N', 'X', 'C', '1'})) {
                    byte[] iv = new byte[16];
                    if (fis.read(iv) != 16) return null;
                    return new VaultCipherDataSource.CtrStreamReader(src, getFastMasterKey(), iv);
                } else if (Arrays.equals(magic, MAGIC_V3)) {
                    return new VaultCipherDataSource.ChunkedGcmReader(src, getOrCreateGcmKey());
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public android.media.MediaDataSource openMediaDataSource(VideoItem item) {
        if (item == null || item.vaultFileName == null) return null;
        final VaultCipherDataSource.StreamReader reader = openStreamReader(item.vaultFileName);
        if (reader == null) return null;
        return new android.media.MediaDataSource() {
            @Override
            public int readAt(long position, byte[] buffer, int offset, int size) throws java.io.IOException {
                int n = reader.readAt(position, buffer, offset, size);
                return n < 0 ? -1 : n;
            }

            @Override
            public long getSize() {
                return reader.length();
            }

            @Override
            public void close() throws java.io.IOException {
                reader.close();
            }
        };
    }

    public android.os.ParcelFileDescriptor openStreamingPipe(VideoItem item) {
        if (item == null || item.vaultFileName == null) return null;
        final VaultCipherDataSource.StreamReader reader = openStreamReader(item.vaultFileName);
        if (reader == null) return null;
        try {
            android.os.ParcelFileDescriptor[] pipe = android.os.ParcelFileDescriptor.createPipe();
            final android.os.ParcelFileDescriptor readSide = pipe[0];
            final android.os.ParcelFileDescriptor writeSide = pipe[1];
            Thread feeder = new Thread(() -> {
                try (java.io.FileOutputStream out = new android.os.ParcelFileDescriptor.AutoCloseOutputStream(writeSide)) {
                    byte[] buf = new byte[65536];
                    long pos = 0L;
                    long total = reader.length();
                    while (pos < total) {
                        int n = reader.readAt(pos, buf, 0, buf.length);
                        if (n <= 0) break;
                        out.write(buf, 0, n);
                        pos += n;
                    }
                    out.flush();
                } catch (Exception ignored) {
                } finally {
                    try { reader.close(); } catch (Exception ignored) {}
                }
            }, "zynk-vault-pipe");
            feeder.setDaemon(true);
            feeder.start();
            return readSide;
        } catch (Exception ignored) {
            try { reader.close(); } catch (Exception ignored2) {}
            return null;
        }
    }

    public void reLockIfNeeded(VideoItem item) {
        // Streaming playback keeps underlying vault container untouched & encrypted at rest.
    }

    private boolean restoreHeaderInPlace(File pub, File hdr) {
        try (DataInputStream dis = new DataInputStream(new FileInputStream(hdr));
             RandomAccessFile raf = new RandomAccessFile(pub, "rw")) {
            byte[] m = new byte[4];
            dis.readFully(m);
            if (!Arrays.equals(m, MAGIC_V4)) return false;
            int hdrLen = dis.readInt(), ivLen = dis.readUnsignedByte();
            byte[] iv = new byte[ivLen];
            dis.readFully(iv);
            int encLen = dis.readInt();
            byte[] enc = new byte[encLen];
            dis.readFully(enc);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, getOrCreateGcmKey(), new GCMParameterSpec(128, iv));
            byte[] plain = c.doFinal(enc);
            raf.seek(0);
            raf.write(plain, 0, Math.min(plain.length, hdrLen));
            return true;
        } catch (Exception e) { return false; }
    }

    private boolean decryptContainerToFile(File src, File dst) {
        try (FileInputStream fis = new FileInputStream(src)) {
            byte[] hdr = new byte[4];
            if (fis.read(hdr) != 4) return false;
            if (Arrays.equals(hdr, MAGIC_H2)) {
                DataInputStream dis = new DataInputStream(fis);
                int plainHdrLen = dis.readInt();
                int ivLen = dis.readUnsignedByte();
                byte[] iv = new byte[ivLen];
                dis.readFully(iv);
                int encLen = dis.readInt();
                byte[] enc = new byte[encLen];
                dis.readFully(enc);
                long dataOffset = 4L + 4L + 1L + ivLen + 4L + encLen;
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, getOrCreateGcmKey(), new GCMParameterSpec(128, iv));
                byte[] plainHdr = c.doFinal(enc);
                try (FileOutputStream fos = new FileOutputStream(dst)) {
                    fos.write(plainHdr, 0, Math.min(plainHdr.length, plainHdrLen));
                }
                long remaining = src.length() - dataOffset;
                if (remaining > 0) {
                    try (FileChannel inCh = new FileInputStream(src).getChannel();
                         FileChannel outCh = new FileOutputStream(dst, true).getChannel()) {
                        transferAll(inCh, dataOffset, remaining, outCh);
                    }
                }
                return true;
            } else if (Arrays.equals(hdr, new byte[]{'N', 'X', 'C', '1'})) {
                byte[] iv = new byte[16];
                if (fis.read(iv) != 16) return false;
                Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
                c.init(Cipher.DECRYPT_MODE, getFastMasterKey(), new IvParameterSpec(iv));
                try (CipherInputStream cis = new CipherInputStream(fis, c);
                     FileOutputStream fos = new FileOutputStream(dst)) {
                    byte[] buf = new byte[262144];
                    int n;
                    while ((n = cis.read(buf)) != -1) fos.write(buf, 0, n);
                }
                return true;
            } else if (Arrays.equals(hdr, MAGIC_V3)) {
                DataInputStream dis = new DataInputStream(fis);
                SecretKey key = getOrCreateGcmKey();
                try (FileOutputStream fos = new FileOutputStream(dst)) {
                    while (dis.available() > 0) {
                        int ivLen = dis.readUnsignedByte();
                        byte[] iv = new byte[ivLen];
                        dis.readFully(iv);
                        int encLen = dis.readInt();
                        byte[] enc = new byte[encLen];
                        dis.readFully(enc);
                        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
                        fos.write(c.doFinal(enc));
                    }
                }
                return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private File resolveRestoreDestination(VideoItem item) {
        if (item.path != null && !item.path.startsWith("content://") && !item.path.isEmpty()) {
            File target = new File(item.path);
            return makeUniqueDestination(target);
        }
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES);
        File restoredDir = new File(dir, "ZynkPlayer");
        if (!restoredDir.exists()) restoredDir.mkdirs();
        String safeTitle = item.title != null && !item.title.isEmpty() ? item.title : ("restored_" + System.currentTimeMillis() + ".mp4");
        return makeUniqueDestination(new File(restoredDir, safeTitle));
    }

    static File makeUniqueDestination(File target) {
        if (!target.exists()) return target;
        File parent = target.getParentFile();
        String name = target.getName();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File cand = new File(parent, stem + " (" + i + ")" + ext);
            if (!cand.exists()) return cand;
        }
        return new File(parent, stem + "_" + System.currentTimeMillis() + ext);
    }

    public boolean restoreFromVault(VideoItem item) {
        File pub = new File(getPublicVaultDir(), item.vaultFileName);
        File hdr = new File(getVaultDir(), item.vaultFileName + ".hdr");
        if (pub.isFile() && hdr.isFile()) {
            if (!restoreHeaderInPlace(pub, hdr)) return false;
            File dst = resolveRestoreDestination(item);
            if (dst.getParentFile() != null) dst.getParentFile().mkdirs();
            if (pub.renameTo(dst)) {
                hdr.delete();
                removeMeta(item.vaultFileName);
                MediaScannerConnection.scanFile(context, new String[]{dst.getAbsolutePath()}, null, null);
                return true;
            }
            try (FileChannel inCh = new FileInputStream(pub).getChannel();
                 FileChannel outCh = new FileOutputStream(dst).getChannel()) {
                transferAll(inCh, 0L, pub.length(), outCh);
                pub.delete();
                hdr.delete();
                removeMeta(item.vaultFileName);
                MediaScannerConnection.scanFile(context, new String[]{dst.getAbsolutePath()}, null, null);
                return true;
            } catch (Exception e) {
                dst.delete();
                reLockIfNeeded(item);
                return false;
            }
        }
        File src = new File(getVaultDir(), item.vaultFileName);
        if (!src.isFile()) return false;
        File dst = resolveRestoreDestination(item);
        if (dst.getParentFile() != null) dst.getParentFile().mkdirs();
        if (decryptContainerToFile(src, dst)) {
            src.delete();
            removeMeta(item.vaultFileName);
            MediaScannerConnection.scanFile(context, new String[]{dst.getAbsolutePath()}, null, null);
            return true;
        }
        dst.delete();
        return false;
    }

    public void deleteVaultItem(VideoItem item) {
        new File(getVaultDir(), item.vaultFileName).delete();
        new File(getVaultDir(), item.vaultFileName + ".hdr").delete();
        new File(getPublicVaultDir(), item.vaultFileName).delete();
        removeMeta(item.vaultFileName);
    }

    static String resolveVaultFolderName(String explicitFolder, String origPath) {
        if (explicitFolder != null && !explicitFolder.trim().isEmpty()) {
            return explicitFolder.trim();
        }
        if (origPath != null && !origPath.startsWith("content://") && !origPath.trim().isEmpty()) {
            File parent = new File(origPath).getParentFile();
            if (parent != null && parent.getName() != null && !parent.getName().trim().isEmpty()) {
                return parent.getName().trim();
            }
        }
        return "Vault";
    }

    private void saveMeta(VideoItem item, String encName) {
        try {
            JSONArray arr = new JSONArray(prefs.getString("vault_meta", "[]"));
            JSONObject o = new JSONObject();
            o.put("title", item.title);
            o.put("origPath", item.path);
            o.put("folder", resolveVaultFolderName(item.folderName, item.path));
            o.put("duration", item.duration);
            o.put("size", item.size);
            o.put("date", System.currentTimeMillis() / 1000L);
            o.put("width", item.width);
            o.put("height", item.height);
            o.put("audioOnly", item.isAudioOnly);
            o.put("mimeType", item.mimeType);
            o.put("vaultFile", encName);
            arr.put(o);
            prefs.edit().putString("vault_meta", arr.toString()).commit();
        } catch (Exception ignored) {}
    }

    private void removeMeta(String encName) {
        try {
            JSONArray arr = new JSONArray(prefs.getString("vault_meta", "[]"));
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                if (!encName.equals(arr.getJSONObject(i).optString("vaultFile"))) next.put(arr.getJSONObject(i));
            }
            prefs.edit().putString("vault_meta", next.toString()).commit();
        } catch (Exception ignored) {}
    }

    public ArrayList<VideoItem> getVaultVideos() {
        ArrayList<VideoItem> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(prefs.getString("vault_meta", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                VideoItem v = new VideoItem();
                v.title = o.optString("title");
                v.path = o.optString("origPath");
                v.folderName = resolveVaultFolderName(o.optString("folder", ""), v.path);
                v.duration = o.optLong("duration");
                v.size = o.optLong("size");
                v.dateAdded = o.optLong("date");
                v.dateModified = v.dateAdded;
                v.width = o.optInt("width");
                v.height = o.optInt("height");
                v.isAudioOnly = o.optBoolean("audioOnly", false);
                v.mimeType = o.optString("mimeType", null);
                v.vaultFileName = o.optString("vaultFile");
                v.isVaultItem = true;
                if (new File(getVaultDir(), v.vaultFileName).isFile() || new File(getPublicVaultDir(), v.vaultFileName).isFile()) list.add(v);
            }
        } catch (Exception ignored) {}
        return list;
    }
}
