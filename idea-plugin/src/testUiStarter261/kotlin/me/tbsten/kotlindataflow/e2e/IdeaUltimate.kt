package me.tbsten.kotlindataflow.e2e

import com.intellij.ide.starter.ide.IdeProductProvider
import com.intellij.ide.starter.models.IdeInfo

/** IDE Starter of build 261 and older: the product list lives in IdeProductProvider. */
fun ideaUltimate(): IdeInfo = IdeProductProvider.IU
