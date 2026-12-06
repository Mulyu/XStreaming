package com.xstreaming.platform.launch

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.xstreaming.app.NativeMainActivity

/**
 * The intent a pinned shortcut or a widget tile fires, and its parser. The
 * action and extras are the ones the RN app's TitleShortcutManagerModule
 * used, so shortcuts and widget tiles pinned by the RN app keep working: they
 * name the old .MainActivity component, which the manifest keeps as an alias
 * of [NativeMainActivity].
 */
object TitleLaunchIntents {
    const val ACTION_OPEN_TITLE = "com.xstreaming.OPEN_TITLE_DETAIL"

    /** NativeMainActivity reads it back with [parse] in onCreate/onNewIntent. */
    @JvmStatic
    @JvmOverloads
    fun build(
        context: Context,
        launch: TitleLaunch,
        target: Class<out Activity> = NativeMainActivity::class.java,
    ): Intent = Intent(context, target).apply {
        action = ACTION_OPEN_TITLE
        putExtra(EXTRA_PROVIDER, launch.provider)
        putExtra(EXTRA_TITLE_NAME, launch.titleName)
        if (launch.isGfn) {
            putExtra(EXTRA_GFN_APP_ID, launch.gfnAppId)
            putExtra(EXTRA_GFN_STORE, launch.gfnStore)
        } else {
            putExtra(EXTRA_PRODUCT_ID, launch.productId)
            putExtra(EXTRA_TITLE_ID, launch.titleId)
            putExtra(EXTRA_XCLOUD_TITLE_ID, launch.xCloudTitleId)
        }
        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    /** Null unless [intent] is a title launch with the id its provider needs. */
    fun parse(intent: Intent?): TitleLaunch? {
        if (intent == null || intent.action != ACTION_OPEN_TITLE) return null
        val provider = intent.getStringExtra(EXTRA_PROVIDER)?.takeIf { it.isNotEmpty() }
            ?: TitleLaunch.PROVIDER_XCLOUD
        val titleName = intent.getStringExtra(EXTRA_TITLE_NAME).orEmpty()
        return if (provider == TitleLaunch.PROVIDER_GFN) {
            val appId = intent.getStringExtra(EXTRA_GFN_APP_ID)?.takeIf { it.isNotEmpty() } ?: return null
            TitleLaunch.gfn(appId, intent.getStringExtra(EXTRA_GFN_STORE).orEmpty(), titleName)
        } else {
            val productId = intent.getStringExtra(EXTRA_PRODUCT_ID)?.takeIf { it.isNotEmpty() } ?: return null
            TitleLaunch(
                provider = provider,
                titleName = titleName,
                productId = productId,
                titleId = intent.getStringExtra(EXTRA_TITLE_ID),
                xCloudTitleId = intent.getStringExtra(EXTRA_XCLOUD_TITLE_ID),
            )
        }
    }

    private const val EXTRA_PROVIDER = "provider"
    private const val EXTRA_PRODUCT_ID = "productId"
    private const val EXTRA_TITLE_ID = "titleId"
    private const val EXTRA_XCLOUD_TITLE_ID = "xCloudTitleId"
    private const val EXTRA_GFN_APP_ID = "gfnAppId"
    private const val EXTRA_GFN_STORE = "gfnStore"
    private const val EXTRA_TITLE_NAME = "titleName"
}
