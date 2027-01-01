/*
 * Copyright 2017-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.oraclecloud.atp.jdbc;

import com.oracle.bmc.database.Database;
import com.oracle.bmc.database.requests.GenerateAutonomousDatabaseWalletRequest;
import io.micronaut.context.ApplicationContext;
import io.micronaut.inject.qualifiers.Qualifiers;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OracleWalletArchiveProviderTest {

    @ParameterizedTest
    @MethodSource("aliasCases")
    void resolvesServiceAlias(String explicitAlias, String suffix, String baseName, String expected) {
        AutonomousDatabaseConfiguration cfg = new AutonomousDatabaseConfiguration();
        cfg.setServiceAlias(explicitAlias);
        cfg.setServiceAliasSuffix(suffix);

        String result = OracleWalletArchiveProvider.resolveServiceAlias(cfg, baseName);
        assertEquals(expected, result);
    }

    @ParameterizedTest
    @MethodSource("missingWalletPasswordCases")
    void generatesWalletPasswordWhenNotConfigured(String configuredPassword) {
        AutonomousDatabaseConfiguration cfg = new AutonomousDatabaseConfiguration();
        cfg.setWalletPassword(configuredPassword);

        String walletPassword = cfg.getWalletPassword();

        assertSame(walletPassword, cfg.getWalletPassword());
        assertEquals(32, walletPassword.length());
        assertTrue(walletPassword.matches(".*[A-Za-z].*"));
        assertTrue(walletPassword.matches(".*[0-9].*"));
    }

    @ParameterizedTest
    @MethodSource("configuredWalletPasswordCases")
    void preservesConfiguredWalletPassword(String configuredPassword) {
        AutonomousDatabaseConfiguration cfg = new AutonomousDatabaseConfiguration();
        cfg.setWalletPassword(configuredPassword);

        assertEquals(configuredPassword, cfg.getWalletPassword());
    }

    @ParameterizedTest
    @MethodSource("invalidConfiguredWalletPasswordCases")
    void rejectsInvalidConfiguredWalletPassword(String configuredPassword) {
        AutonomousDatabaseConfiguration cfg = new AutonomousDatabaseConfiguration();
        cfg.setOcid("ocid1.autonomousdatabase.oc1..example");
        cfg.setWalletPassword(configuredPassword);
        AtomicReference<String> requestPassword = new AtomicReference<>();
        OracleWalletArchiveProvider provider = new OracleWalletArchiveProvider(databaseCapturingWalletRequest(requestPassword));

        assertThrows(IllegalArgumentException.class, () -> provider.loadWalletArchive(cfg));
        assertNull(requestPassword.get());
    }

    @ParameterizedTest
    @MethodSource("invalidConfiguredWalletPasswordCases")
    void ignoresInvalidWalletPasswordOfDatasourceWithoutOcid(String configuredPassword) {
        try (ApplicationContext context = ApplicationContext.run(Map.of(
            "datasources.other.url", "jdbc:h2:mem:other",
            "datasources.other.wallet-password", configuredPassword))) {
            AutonomousDatabaseConfiguration cfg = context.getBean(AutonomousDatabaseConfiguration.class, Qualifiers.byName("other"));

            assertNull(cfg.getOcid());
            assertEquals(configuredPassword, cfg.getWalletPassword());
        }
    }

    @ParameterizedTest
    @MethodSource("missingWalletPasswordCases")
    void generatesSameWalletPasswordForConcurrentAccess(String configuredPassword) {
        AutonomousDatabaseConfiguration cfg = new AutonomousDatabaseConfiguration();
        cfg.setWalletPassword(configuredPassword);

        Set<String> walletPasswords = IntStream.range(0, 64)
            .parallel()
            .mapToObj(i -> cfg.getWalletPassword())
            .collect(Collectors.toSet());

        assertEquals(1, walletPasswords.size());
    }

    @ParameterizedTest
    @MethodSource("missingWalletPasswordCases")
    void sendsGeneratedWalletPasswordToWalletRequest(String configuredPassword) {
        AutonomousDatabaseConfiguration cfg = new AutonomousDatabaseConfiguration();
        cfg.setOcid("ocid1.autonomousdatabase.oc1..example");
        cfg.setServiceAlias("example_high");
        cfg.setWalletPassword(configuredPassword);
        AtomicReference<String> requestPassword = new AtomicReference<>();
        OracleWalletArchiveProvider provider = new OracleWalletArchiveProvider(databaseCapturingWalletRequest(requestPassword));

        assertThrows(ExpectedRequestCapturedException.class, () -> provider.loadWalletArchive(cfg));
        assertNotNull(requestPassword.get());
        assertEquals(cfg.getWalletPassword(), requestPassword.get());
    }

    private static Stream<Arguments> aliasCases() {
        return Stream.of(
            Arguments.of(null, null, "mydb", "mydb_high"),
            Arguments.of(null, "tp", "mydb", "mydb_tp"),
            Arguments.of("custom_alias", "tp", "mydb", "custom_alias")
        );
    }

    private static Stream<Arguments> missingWalletPasswordCases() {
        return Stream.of(
            Arguments.of((String) null),
            Arguments.of(""),
            Arguments.of("   ")
        );
    }

    private static Stream<Arguments> configuredWalletPasswordCases() {
        return Stream.of(
            Arguments.of("micronaut.1"),
            Arguments.of("micronaut!"),
            Arguments.of("abcdefghijklmnopqrstuvwxyz123456")
        );
    }

    private static Stream<Arguments> invalidConfiguredWalletPasswordCases() {
        return Stream.of(
            Arguments.of("short1"),
            Arguments.of("abcdefgh"),
            Arguments.of("12345678"),
            Arguments.of("abcdefg ")
        );
    }

    private static Database databaseCapturingWalletRequest(AtomicReference<String> requestPassword) {
        return (Database) Proxy.newProxyInstance(
            Database.class.getClassLoader(),
            new Class<?>[] { Database.class },
            (proxy, method, args) -> {
                if ("generateAutonomousDatabaseWallet".equals(method.getName())) {
                    GenerateAutonomousDatabaseWalletRequest request = (GenerateAutonomousDatabaseWalletRequest) args[0];
                    requestPassword.set(request.getGenerateAutonomousDatabaseWalletDetails().getPassword());
                    throw new ExpectedRequestCapturedException();
                }
                if ("toString".equals(method.getName())) {
                    return "Database proxy";
                }
                throw new UnsupportedOperationException(method.getName());
            });
    }

    private static final class ExpectedRequestCapturedException extends RuntimeException {
    }
}
