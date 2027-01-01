import { ConfigurationProperties } from "java:io.micronaut.context.annotation";
import type { int } from "micronaut";

// tag::class[]
@ConfigurationProperties("my-secrets")
export class MySecretsConfig {

    constructor(readonly one: string,
                readonly two: string,
                readonly three: boolean,
                readonly four: int,
                readonly five: number) {
    }
}
// end::class[]
