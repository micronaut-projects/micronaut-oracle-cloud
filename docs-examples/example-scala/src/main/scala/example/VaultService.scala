package example

import com.oracle.bmc.vault.Vaults
import jakarta.inject.Inject
import jakarta.inject.Singleton

import scala.compiletime.uninitialized

@Singleton
class VaultService:

  // tag::inject[]
  @Inject
  var vault: Vaults = uninitialized
  // end::inject[]
