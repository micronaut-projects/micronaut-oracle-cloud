import { Property } from "java:io.micronaut.context.annotation";
import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { MySecretsConfig } from "./MySecretsConfig";
import { VaultSecrets } from "./VaultSecrets";

// The secrets read from Oracle Cloud Vault are supplied as test properties
@MicronautTest
@Property({ name: "SECRET_ONE", value: "Value One" })
@Property({ name: "SECRET_TWO", value: "value two" })
@Property({ name: "my-secrets.one", value: "Value One" })
@Property({ name: "my-secrets.two", value: "value two" })
@Property({ name: "my-secrets.three", value: "true" })
@Property({ name: "my-secrets.four", value: "42" })
@Property({ name: "my-secrets.five", value: "3.16" })
export class VaultSecretsTest {
    @Inject private readonly vaultSecrets!: VaultSecrets;

    @Inject private readonly mySecretsConfig!: MySecretsConfig;

    @Test
    injectsTheSecrets(): void {
        Assertions.assertEquals("Value One", this.vaultSecrets.secretOne);
        Assertions.assertEquals("value two", this.vaultSecrets.secretTwo);
    }

    @Test
    bindsTheSecretsToConfiguration(): void {
        Assertions.assertEquals("Value One", this.mySecretsConfig.one);
        Assertions.assertEquals("value two", this.mySecretsConfig.two);
        Assertions.assertTrue(this.mySecretsConfig.three);
        Assertions.assertEquals(42, this.mySecretsConfig.four);
        Assertions.assertEquals(3.16, this.mySecretsConfig.five);
    }
}
