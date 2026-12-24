import { Property, Value } from "java:io.micronaut.context.annotation";
import { Singleton } from "java:jakarta.inject";

@Singleton
export class VaultSecrets {

    // tag::value[]
    @Value("${SECRET_ONE}") readonly secretOne!: string;
    // end::value[]

    // tag::property[]
    @Property({ name: "SECRET_TWO" }) readonly secretTwo!: string;
    // end::property[]
}
