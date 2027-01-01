import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { VaultService } from "./VaultService";

// The Vault client is created with the mock authentication details provider of src/test/java
@MicronautTest
export class VaultServiceTest {
    @Inject private readonly vaultService!: VaultService;

    @Test
    injectsTheVaultClient(): void {
        Assertions.assertNotNull(this.vaultService.getVault());
    }
}
