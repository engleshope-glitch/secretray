package com.couplediary.ourtwo

import android.app.Application
import com.couplediary.ourtwo.data.TokenStore

class CoupleApplication : Application() {

    lateinit var tokens: TokenStore
        private set

    override fun onCreate() {
        super.onCreate()
        tokens = TokenStore(this)
    }
}
