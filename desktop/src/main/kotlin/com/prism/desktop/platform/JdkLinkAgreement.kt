package com.prism.desktop.platform

import com.prism.music.connect.LinkAgreement
import java.math.BigInteger
import java.security.KeyFactory
import java.security.SecureRandom
import java.security.spec.NamedParameterSpec
import java.security.spec.XECPrivateKeySpec
import java.security.spec.XECPublicKeySpec
import javax.crypto.KeyAgreement

/** Standard JCA X25519; exact RFC7748 byte encoding matches the original Android peer. */
internal object JdkLinkAgreement:LinkAgreement {
    private val random=SecureRandom()
    override fun newPrivateKey()=ByteArray(32).also(random::nextBytes)
    override fun publicKey(privateKey:ByteArray)=requireNotNull(shared(privateKey,ByteArray(32).also{it[0]=9}))
    override fun shared(privateKey:ByteArray,publicKey:ByteArray):ByteArray?=runCatching{
        require(privateKey.size==32&&publicKey.size==32)
        val spec=NamedParameterSpec.X25519;val factory=KeyFactory.getInstance("X25519")
        val u=publicKey.copyOf().also{it[31]=(it[31].toInt() and 127).toByte()}
        val secret=KeyAgreement.getInstance("X25519").apply{init(factory.generatePrivate(XECPrivateKeySpec(spec,privateKey)));doPhase(factory.generatePublic(XECPublicKeySpec(spec,BigInteger(1,u.reversedArray()))),true)}.generateSecret()
        secret.takeUnless{it.all{b->b==0.toByte()}}
    }.getOrNull()
}
