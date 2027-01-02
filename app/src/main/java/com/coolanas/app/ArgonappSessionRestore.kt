package com.coolanas.app

/**
 * A cached account ID is only a hint for offline UI. Server-side profile requests
 * must wait until Supabase Auth has restored and authenticated the saved session.
 */
internal fun shouldLoadArgonappProfile(userId: String?, sessionAuthenticated: Boolean): Boolean =
    sessionAuthenticated && !userId.isNullOrBlank()
