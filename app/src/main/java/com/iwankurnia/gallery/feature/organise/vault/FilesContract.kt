package com.iwankurnia.gallery.feature.organise.vault

/**
 * The names in Files' vault contract, copied from Files' `VaultContract`
 * (files-android: feature/vault/VaultProvider.kt; described in docs/VAULT_PROVIDER.md). Gallery
 * has no code dependency on Files: these strings are the whole interface.
 */
internal object FilesContract {
    const val PACKAGE = "com.iwankurnia.files"
    const val AUTHORITY = "com.iwankurnia.files.vault"
    const val PERMISSION = "com.iwankurnia.files.permission.VAULT"

    /** Explicit intent action that opens Files' unlock screen and returns RESULT_OK once unlocked. */
    const val ACTION_UNLOCK_VAULT = "com.iwankurnia.files.action.UNLOCK_VAULT"

    /** Where to get Files (no store: it is side-loaded from its GitHub releases). */
    const val RELEASES_URL = "https://github.com/iwankurnia/files-android/releases/latest"

    const val PATH_ITEMS = "items"

    /**
     * items/<id>/thumb: the item's thumbnail, kept encrypted inside the vault by Files and handed
     * over decrypted (JPEG, longest side [THUMB_PX], already upright). FileNotFoundException when
     * there is none, or from a Files that doesn't keep thumbnails yet: then decode the item itself.
     */
    const val PATH_THUMB = "thumb"
    const val THUMB_PX = 512

    // Columns of "items".
    const val COL_ID = "id"
    const val COL_NAME = "name"
    const val COL_MIME = "mime"
    const val COL_SIZE = "size"
    const val COL_MODIFIED = "modified"
    const val COL_DATE_TAKEN = "date_taken"
    const val COL_WIDTH = "width"
    const val COL_HEIGHT = "height"
    const val COL_IS_VIDEO = "is_video"
    const val COL_RELATIVE_PATH = "relative_path"
    const val COL_DURATION_MS = "duration_ms"
    const val COL_ORIENTATION = "orientation"
    const val COL_KIND = "kind"
    const val COL_ADDED_AT = "added_at"
    const val COL_ADDED_BY = "added_by"
    val COLUMNS = arrayOf(
        COL_ID, COL_NAME, COL_MIME, COL_SIZE, COL_MODIFIED, COL_DATE_TAKEN, COL_WIDTH, COL_HEIGHT, COL_IS_VIDEO,
        COL_RELATIVE_PATH, COL_DURATION_MS, COL_ORIENTATION, COL_KIND, COL_ADDED_AT, COL_ADDED_BY,
    )

    // call() methods.
    const val METHOD_UNLOCK_STATE = "unlock_state"
    const val METHOD_HAS_PIN = "has_pin"
    const val METHOD_ADOPT_PIN = "adopt_pin"
    const val METHOD_LOCK = "lock"
    const val METHOD_ADD = "add"
    const val METHOD_TAKE_OUT = "take_out"
    const val METHOD_REMOVE = "remove"

    // call() extras and results.
    const val EXTRA_FD = "fd"
    const val EXTRA_NAME = "name"
    const val EXTRA_MIME = "mime"
    const val EXTRA_MODIFIED = "modified"
    const val EXTRA_DATE_TAKEN = "date_taken"
    const val EXTRA_WIDTH = "width"
    const val EXTRA_HEIGHT = "height"
    const val EXTRA_IS_VIDEO = "is_video"
    const val EXTRA_DURATION_MS = "duration_ms"
    const val EXTRA_ORIENTATION = "orientation"
    const val EXTRA_ORIGINAL_PATH = "original_path"
    const val EXTRA_RELATIVE_PATH = "relative_path"
    const val EXTRA_CLIENT_KEY = "client_key"
    const val EXTRA_SALT = "salt"
    const val EXTRA_HASH = "hash"
    const val EXTRA_ITERATIONS = "iterations"
    const val EXTRA_FINGERPRINT = "fingerprint"
    const val EXTRA_PIN_LENGTH = "pin_length"
    const val RESULT_OK = "ok"
    const val RESULT_ERROR = "error"
    const val RESULT_MESSAGE = "message"
    const val RESULT_ID = "id"
    const val RESULT_SIZE = "size"
    const val RESULT_SHA256 = "sha256"
    const val RESULT_EXISTING = "existing"
    const val RESULT_PATH = "path"
    const val RESULT_UNLOCKED = "unlocked"
    const val RESULT_HAS_PIN = "has_pin"

    // Error codes in RESULT_ERROR.
    const val ERROR_LOCKED = "locked"
    const val ERROR_NOT_FOUND = "not_found"
    const val ERROR_BAD_REQUEST = "bad_request"
    const val ERROR_NOT_ALLOWED = "not_allowed"
    const val ERROR_HAS_PIN = "has_pin"
    const val ERROR_NO_SPACE = "no_space"
    const val ERROR_MISMATCH = "mismatch"
    const val ERROR_KEY_CONFLICT = "key_conflict"
    const val ERROR_FAILED = "failed"

    /** Gallery's own codes, for things that go wrong before Files answers. */
    const val ERROR_UNREACHABLE = "unreachable"
}

/** Calm, British-English sentences for every error code. Files' own `message` wins when it sends one. */
internal object FilesMessages {
    const val UNREACHABLE = "Couldn't reach the Files app. Check it's installed and up to date, then try again."
    const val NO_ACCESS = "Files didn't let Gallery into its vault. Both apps need to be signed by the same developer."
    const val STOPPED = "The Files app stopped while it was working. Nothing was lost; try again."
    const val LOCKED = "The vault is locked. Unlock it in Files and try again."

    fun forCode(code: String?, message: String?): String {
        message?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return when (code) {
            FilesContract.ERROR_LOCKED -> LOCKED
            FilesContract.ERROR_NOT_FOUND -> "That item isn't in the vault any more."
            FilesContract.ERROR_BAD_REQUEST -> "Files didn't understand that request. Update Gallery and Files, then try again."
            FilesContract.ERROR_NOT_ALLOWED -> "Files didn't allow that."
            FilesContract.ERROR_HAS_PIN -> "The vault in Files already has a PIN; that PIN stays."
            FilesContract.ERROR_NO_SPACE -> "Not enough space on the phone."
            FilesContract.ERROR_MISMATCH -> "The copy in the vault didn't match the original, so it wasn't kept."
            FilesContract.ERROR_KEY_CONFLICT -> "The vault already holds a different file for this photo."
            FilesContract.ERROR_UNREACHABLE -> UNREACHABLE
            else -> "Files couldn't do that just now. Try again in a moment."
        }
    }
}
