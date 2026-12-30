package app.bgplayer

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.core.content.ContextCompat

/**
 * ロック画面の上に出す、分割の再生中画面。見た目と動きは MainActivity の分割とまったく同じものを使う。
 * 画面を消したとき（設定がオンのとき。PlaybackService が開く）か、ロック画面の通知をタップすると出る。
 * 設定や曲の一覧には移れないので、ロックしたままでも操作できるのは再生とタイマーだけ。
 */
class LockPlayerActivity : MainActivity() {
    companion object {
        /** ロックされていなくても閉じずに出す（画面を消した直後・設定からの「試す」） */
        const val EXTRA_KEEP = "keep"
    }

    override val lockMode: Boolean get() = true

    private val km by lazy { getSystemService(KeyguardManager::class.java) }

    // 指紋や暗証番号でロックが解除されたら、この画面は役目を終える
    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        super.onCreate(savedInstanceState)
        ContextCompat.registerReceiver(
            this, unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        openAppIfUnlocked(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openAppIfUnlocked(intent)
    }

    /** ロックされていないときに通知をタップした場合は、ふつうの画面を開く */
    private fun openAppIfUnlocked(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_KEEP, false) == true || km.isKeyguardLocked) return
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun leaveLock() {
        if (!km.isKeyguardLocked) {
            finish()
            return
        }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = finish()
        })
    }

    override fun onDestroy() {
        unregisterReceiver(unlocked)
        super.onDestroy()
    }
}
