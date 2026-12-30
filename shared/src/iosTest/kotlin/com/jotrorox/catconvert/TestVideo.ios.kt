package com.jotrorox.catconvert

import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

internal actual fun testDevice(): Device = AppleDevice()

internal actual fun testFolder(): String = AppleStorage(NSTemporaryDirectory() + "test-" + NSUUID().UUIDString).newFolder()
