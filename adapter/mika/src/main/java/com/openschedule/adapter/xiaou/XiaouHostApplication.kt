package com.openschedule.adapter.xiaou

import com.wangzan101.mika.MikaApp

/**
 * 宿主 Application 基类。Mika 引擎内部会把 applicationContext 强转为 MikaApp，
 * 所以由适配层统一继承，app 只继承这一个基类、不直接引用 Mika 的类型。
 */
open class XiaouHostApplication : MikaApp()