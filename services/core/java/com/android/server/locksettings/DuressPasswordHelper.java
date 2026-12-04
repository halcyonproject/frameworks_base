package com.android.server.locksettings;

import android.annotation.Nullable;
import android.os.HandlerThread;
import android.os.UserHandle;
import android.util.Slog;

import com.android.internal.widget.LockscreenCredential;
import com.android.internal.widget.VerifyCredentialResponse;

import java.util.Objects;
import java.util.UUID;

import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_NONE;
import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_PASSWORD;
import static com.android.internal.widget.LockPatternUtils.CREDENTIAL_TYPE_PIN;

public class DuressPasswordHelper {
    static final String TAG = DuressPasswordHelper.class.getSimpleName();

    private final LockSettingsService lockSettingsService;
    private final LockSettingsStorage lockSettingsStorage;
    private final SyntheticPasswordManager spManager;
    private final HandlerThread backgroundThread;

    DuressPasswordHelper(LockSettingsService lockSettingsService,
            LockSettingsStorage lockSettingsStorage, SyntheticPasswordManager spManager) {
        var bgThread = new HandlerThread(UUID.randomUUID().toString());
        bgThread.start();
        this.backgroundThread = bgThread;
        this.lockSettingsService = lockSettingsService;
        this.lockSettingsStorage = lockSettingsStorage;
        this.spManager = spManager;
    }

    protected void onVerifyCredentialResult(@Nullable VerifyCredentialResponse res, @Nullable LockscreenCredential credential) {
        if (res != null && res.isMatched()) {
            return;
        }

        if (credential == null) {
            return;
        }

        // original credential is zeroized after this method returns
        LockscreenCredential credentialCopy = credential.duplicate();

        // credential verification is slow, don't block the current (usually binder) thread
        backgroundThread.getThreadHandler().post(() -> {
            final boolean isDuressCredential;
            try {
                isDuressCredential = isDuressCredential(credentialCopy);
            } finally {
                // invalid credential might be similar to the actual credential
                credentialCopy.zeroize();
            }
            if (isDuressCredential) {
                DuressWipe.run(lockSettingsService.getContext());
            }
        });
    }

    private void checkOwnerCredential(LockscreenCredential ownerCredential) {
        int userId = UserHandle.USER_SYSTEM;

        if (lockSettingsService.getCredentialType(userId) == CREDENTIAL_TYPE_NONE) {
            if (!ownerCredential.isNone()) {
                throw new IllegalArgumentException("!ownerCredential.isNone()");
            }
        } else {
            LockscreenCredential ownerCopy = ownerCredential.duplicate();
            VerifyCredentialResponse response;
            try {
                response = lockSettingsService.checkCredential(ownerCopy, userId, null);
            } finally {
                ownerCopy.zeroize();
            }

            if (!response.isMatched()) {
                throw new SecurityException("owner credential verification failed; " + response);
            }
        }
    }

    protected void setDuressCredentials(LockscreenCredential ownerCredential,
                                 LockscreenCredential pin, LockscreenCredential password) {
        Objects.requireNonNull(ownerCredential, "ownerCredential");
        Objects.requireNonNull(pin, "pin");
        Objects.requireNonNull(password, "password");

        checkOwnerCredential(ownerCredential);

        if (pin.isNone() && password.isNone()) {
            // exception handling is delegated to the caller
            DuressCredentials.delete(lockSettingsStorage);
            Slog.d(TAG, "deleted duress credentials");
            return;
        }

        if (!pin.isNone()) {
            DuressCredential.validate(pin, CREDENTIAL_TYPE_PIN);
            if (!ownerCredential.isNone() && ownerCredential.equals(pin)) {
                throw new IllegalArgumentException("duress PIN cannot match owner credential");
            }
        }
        if (!password.isNone()) {
            DuressCredential.validate(password, CREDENTIAL_TYPE_PASSWORD);
            if (!ownerCredential.isNone() && ownerCredential.equals(password)) {
                throw new IllegalArgumentException("duress password cannot match owner credential");
            }
        }

        // exception handling is delegated to the caller
        DuressCredentials.create(spManager, pin, password).save(lockSettingsStorage);
    }

    protected boolean hasDuressCredentials(LockscreenCredential ownerCredential) {
        checkOwnerCredential(ownerCredential);
        return DuressCredentials.maybeGet(lockSettingsStorage) != null;
    }

    private boolean isDuressCredential(LockscreenCredential credential) {
        int credentialType = credential.getType();
        switch (credentialType) {
            case CREDENTIAL_TYPE_PIN:
            case CREDENTIAL_TYPE_PASSWORD:
                DuressCredentials dc = DuressCredentials.maybeGet(lockSettingsStorage);
                DuressCredential c = dc != null ? dc.get(credentialType) : null;
                return c != null && c.verify(spManager, credential);
            default:
                return false;
        }
    }
}
