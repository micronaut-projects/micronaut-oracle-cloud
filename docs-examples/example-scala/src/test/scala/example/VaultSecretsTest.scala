package example

import io.micronaut.context.annotation.Property
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

import scala.compiletime.uninitialized

// The secrets read from Oracle Cloud Vault are supplied as test properties
@MicronautTest
@Property(name = "SECRET_ONE", value = "Value One")
@Property(name = "SECRET_TWO", value = "value two")
@Property(name = "my-secrets.one", value = "Value One")
@Property(name = "my-secrets.two", value = "value two")
@Property(name = "my-secrets.three", value = "true")
@Property(name = "my-secrets.four", value = "42")
@Property(name = "my-secrets.five", value = "3.16")
class VaultSecretsTest:

  @Inject
  var vaultSecrets: VaultSecrets = uninitialized

  @Inject
  var mySecretsConfig: MySecretsConfig = uninitialized

  @Test
  def testSecrets(): Unit =
    assertEquals("Value One", vaultSecrets.secretOne)
    assertEquals("value two", vaultSecrets.secretTwo)

  @Test
  def testSecretsConfiguration(): Unit =
    assertEquals(MySecretsConfig("Value One", "value two", true, 42, 3.16), mySecretsConfig)
