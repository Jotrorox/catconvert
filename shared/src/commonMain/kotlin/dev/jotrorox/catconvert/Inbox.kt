package dev.jotrorox.catconvert

import kotlinx.coroutines.channels.Channel

/** Photos that other apps share with this one, waiting to be opened. */
class Inbox {
    internal val images = Channel<List<IncomingImage>>(Channel.UNLIMITED)
}
