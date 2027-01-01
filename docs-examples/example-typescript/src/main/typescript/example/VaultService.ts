import { Vaults } from "java:com.oracle.bmc.vault";
import { Inject, Singleton } from "java:jakarta.inject";

@Singleton
export class VaultService {

    // tag::inject[]
    @Inject
    private readonly vault!: Vaults;
    // end::inject[]

    getVault(): Vaults {
        return this.vault;
    }
}
