package example.mock

import io.micronaut.context.annotation.Context
import io.micronaut.context.annotation.Replaces
import io.micronaut.oraclecloud.core.TenancyIdProvider
import jakarta.inject.Singleton

@Context
@Singleton
@Replaces(classOf[TenancyIdProvider])
class MockTenancyIdProvider extends TenancyIdProvider:

  override def getTenancyId: String = MockData.tenancyId
