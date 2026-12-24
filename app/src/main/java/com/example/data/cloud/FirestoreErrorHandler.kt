package com.example.data.cloud

import android.util.Log
import com.example.BuildConfig
import com.example.util.CrashLogStore
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = Firebase.auth.currentUser
    val isDebug = BuildConfig.DEBUG

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            if (isDebug) {
                put("email", provider.email)
            }
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("signedIn", currentUser != null)
        put("emailVerified", currentUser?.isEmailVerified)
        if (isDebug) {
            put("userId", currentUser?.uid)
            put("email", currentUser?.email)
            put("tenantId", currentUser?.tenantId)
        }
        put("providerInfo", JSONArray(providerInfoList))
    }

    val safeErrorMessage = CrashLogStore.redactSensitiveText(
        rootError.message ?: rootError.javaClass.simpleName,
    )
    val safePath = path?.let { CrashLogStore.redactSensitiveText(it) }

    val errorInfoJson = JSONObject().apply {
        put("error", safeErrorMessage)
        put("operationType", operationType.value)
        put("path", safePath)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    if (isDebug) {
        Log.e("FirestoreError", "Firestore Error: $jsonString")
    } else {
        val code = (rootError as? FirebaseFirestoreException)?.code?.name ?: rootError.javaClass.simpleName
        Log.e("FirestoreError", "Firestore ${operationType.value} failed ($code)")
    }
    return jsonString
}
