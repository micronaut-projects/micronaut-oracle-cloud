package example.mock

import com.oracle.bmc.auth.AuthCachingPolicy
import com.oracle.bmc.auth.AuthenticationDetailsProvider
import io.micronaut.context.annotation.Primary
import io.micronaut.context.annotation.Replaces
import jakarta.inject.Singleton

import java.io.InputStream

@AuthCachingPolicy(cacheKeyId = false, cachePrivateKey = false)
@Singleton
@Replaces(classOf[AuthenticationDetailsProvider])
@Primary
class MockAuthenticationDetailsProvider extends AuthenticationDetailsProvider:

  override def getKeyId: String = null

  override def getPrivateKey: InputStream = null

  override def getPassPhrase: String = null

  override def getPassphraseCharacters: Array[Char] = null

  override def getFingerprint: String = ""

  override def getTenantId: String = ""

  override def getUserId: String = ""
