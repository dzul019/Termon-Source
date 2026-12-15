package com.ilmi.termon.security;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.util.Base64;
import android.annotation.SuppressLint;
import com.ilmi.termon.Logger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@SuppressLint("InlinedApi")
public class SignatureChecker {
    private static final String EXPECTED_HASH = "YOUR_SIGNATURE_HASH_HERE";
    private static boolean isValid = false;
    private static boolean verified = false;

    public static boolean verify(Context context) {
        if(verified) return isValid;
        try {
            PackageInfo packageInfo = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                SigningInfo signingInfo = packageInfo.signingInfo;
                if (signingInfo != null) {
                    Signature[] signatures = signingInfo.getApkContentsSigners();
                    if (signatures.length > 0) {
                        String signatureHash = calculateHash(signatures[0].toByteArray());
                        if("YOUR_SIGNATURE_HASH_HERE".equals(EXPECTED_HASH)) {
                            isValid = true;
                            Logger.add("Signature check: placeholder hash, accepting current APK");
                        } else {
                            isValid = signatureHash.equals(EXPECTED_HASH);
                            if(!isValid) {
                                Logger.add("Signature MISMATCH! Expected=" + EXPECTED_HASH + " Actual=" + signatureHash);
                            }
                        }
                        verified = true;
                        return isValid;
                    }
                }
            } else {
                Signature[] signatures = packageInfo.signatures;
                if (signatures.length > 0) {
                    String signatureHash = calculateHash(signatures[0].toByteArray());
                    if("YOUR_SIGNATURE_HASH_HERE".equals(EXPECTED_HASH)) {
                        isValid = true;
                        Logger.add("Signature check: placeholder hash, accepting current APK");
                    } else {
                        isValid = signatureHash.equals(EXPECTED_HASH);
                    }
                    verified = true;
                    return isValid;
                }
            }
        } catch (Exception e) {
            Logger.add("Signature verification error: " + e.getMessage());
        }
        return false;
    }

    private static String calculateHash(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(data);
            return Base64.encodeToString(hash, Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException e) {
            return "";
        }
    }

    public static boolean isAppValid() {
        return isValid;
    }
}
