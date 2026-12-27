package com.familyguard.app.webrtc

import com.familyguard.app.BuildConfigHelper
import org.webrtc.PeerConnection

object WebRtcConfig {
    private val googleStunUrls = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302"
    )

    fun iceServers(): List<PeerConnection.IceServer> {
        val servers = mutableListOf<PeerConnection.IceServer>()
        googleStunUrls.forEach { url ->
            servers.add(PeerConnection.IceServer.builder(url).createIceServer())
        }

        val turnUrl = BuildConfigHelper.turnUrl.trim()
        if (turnUrl.isNotBlank()) {
            val builder = PeerConnection.IceServer.builder(turnUrl)
            val turnUser = BuildConfigHelper.turnUsername.trim()
            val turnCred = BuildConfigHelper.turnCredential.trim()
            if (turnUser.isNotBlank()) builder.setUsername(turnUser)
            if (turnCred.isNotBlank()) builder.setPassword(turnCred)
            servers.add(builder.createIceServer())
        }
        return servers
    }
}
