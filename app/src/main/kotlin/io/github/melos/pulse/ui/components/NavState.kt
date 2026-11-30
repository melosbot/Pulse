package io.github.melos.pulse.ui.components

import androidx.compose.runtime.compositionLocalOf

/**
 * 当前 NavDisplay entry 是否在栈顶。
 *
 * Miuix 的 NavEntryHost 会把被覆盖的 entry 也留在组合里（这样滚动位置不丢），
 * 于是页面级的 BackHandler 在详情页盖上来之后仍然注册着，会把「返回」抢走。
 * 所有页面级返回键都要与它求与。
 */
val LocalIsTopRoute = compositionLocalOf { true }
