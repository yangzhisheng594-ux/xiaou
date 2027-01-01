// Copyright 2026 wangzan101. Apache-2.0. Adapted from Mika ShizukuShellUserService
// and ShizukuController for XiaoU. Only the fixed UID diagnostic is exposed.
package com.openschedule.adapter.xiaou

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import androidx.annotation.Keep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

private const val DESCRIPTOR = "com.youyou.xiaou.ShizukuIdentity"
private const val DESTROY_RAW_TRANSACTION = 16777114
private const val UID_CHECK = IBinder.FIRST_CALL_TRANSACTION

@Keep
class ShizukuIdentity(context: Context) : Binder() {
    private val allowedUid = context.packageManager.getApplicationInfo(context.packageName, 0).uid

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val caller = getCallingUid()
        val own = Process.myUid()
        if (code == DESTROY_RAW_TRANSACTION || code == FIRST_CALL_TRANSACTION + DESTROY_RAW_TRANSACTION) {
            if (own != 2000 && own != 0) return false
            if (caller != allowedUid && caller != own && caller != 2000 && caller != 0) throw SecurityException()
            reply?.writeNoException()
            exitProcess(0)
        }
        if (code != UID_CHECK || reply == null) return super.onTransact(code, data, reply, flags)
        if (caller != allowedUid) throw SecurityException()
        data.enforceInterface(DESCRIPTOR)
        val process = ProcessBuilder("/system/bin/id", "-u").start()
        val uid = try {
            check(process.waitFor(2, TimeUnit.SECONDS) && process.exitValue() == 0)
            process.inputStream.bufferedReader().use { it.readLine().trim().toInt() }
        } finally { process.destroy() }
        check(uid == own)
        reply.writeNoException()
        reply.writeInt(uid)
        return true
    }
}

internal suspend fun checkShizukuIdentity(context: Context): Int? = withTimeoutOrNull(6500) {
    val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, ShizukuIdentity::class.java.name))
        .daemon(false).processNameSuffix("identity").version(appVersionCode(context))
    val connected = CompletableDeferred<IBinder?>()
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) { connected.complete(binder) }
        override fun onServiceDisconnected(name: ComponentName?) { connected.complete(null) }
    }
    try {
        Shizuku.bindUserService(args, connection)
        val remote = connected.await() ?: return@withTimeoutOrNull null
        withContext(Dispatchers.IO) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR)
                check(remote.transact(UID_CHECK, data, reply, 0))
                reply.readException()
                reply.readInt().also { check(it == Shizuku.getUid()) }
            } finally { data.recycle(); reply.recycle() }
        }
    } finally { runCatching { Shizuku.unbindUserService(args, connection, true) } }
}

@Suppress("DEPRECATION")
private fun appVersionCode(context: Context): Int = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionCode
}.getOrDefault(0)