package example

import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import jakarta.inject.Inject
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

import scala.compiletime.uninitialized

// The Vault client is created with the mock authentication details provider of example.mock
@MicronautTest
class VaultServiceTest:

  @Inject
  var vaultService: VaultService = uninitialized

  @Test
  def testVaultClientIsInjected(): Unit = assertNotNull(vaultService.vault)
