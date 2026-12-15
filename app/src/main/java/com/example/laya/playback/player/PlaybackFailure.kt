package com.example.laya.playback.player

enum class PlaybackFailure(val message: String) {
    UNAVAILABLE("This track is unavailable. Check that its file or stream is still accessible."),
    NETWORK("The stream could not be reached. Check your connection."),
    STREAM_TLS("A secure connection to the streaming server could not be verified."),
    UNSUPPORTED("This audio format could not be played."),
    OTHER("Playback stopped unexpectedly."),
    CONNECTION("The playback service could not be reached.")
}
