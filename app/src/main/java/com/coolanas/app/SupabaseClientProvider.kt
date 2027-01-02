package com.coolanas.app

import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.ExternalAuthAction
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage

object SupabaseClientProvider {
    const val AUTH_REDIRECT_SCHEME = "argonplat"
    const val AUTH_REDIRECT_HOST = "auth-callback"
    const val AUTH_REDIRECT_URL = "$AUTH_REDIRECT_SCHEME://$AUTH_REDIRECT_HOST"

    val client = createSupabaseClient(
        supabaseUrl = BuildConfig.SUPABASE_URL,
        supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
    ) {
        install(Auth) {
            // Keep all auth methods signed in across process death and lifecycle changes.
            autoLoadFromStorage = true
            autoSaveToStorage = true
            alwaysAutoRefresh = true
            enableLifecycleCallbacks = true
            flowType = FlowType.PKCE
            scheme = AUTH_REDIRECT_SCHEME
            host = AUTH_REDIRECT_HOST
            defaultExternalAuthAction = ExternalAuthAction.CustomTabs()
        }
        install(Functions)
        install(Postgrest)
        install(Realtime)
        install(Storage)
    }
}
