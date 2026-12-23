package com.spiritfenix.veil.crypto

class SendingState(val chainKey: ByteArray, val counter: Int)
class ReceivingState(val chainKey: ByteArray, val expected: Int, val skipped: Map<Int, ByteArray>)