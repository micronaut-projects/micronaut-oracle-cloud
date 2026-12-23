package io.micronaut.oraclecloud.logging

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.PatternLayout
import ch.qos.logback.classic.spi.LoggingEvent
import ch.qos.logback.core.encoder.LayoutWrappingEncoder
import ch.qos.logback.core.read.ListAppender
import io.micronaut.runtime.ApplicationConfiguration
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.runtime.server.event.ServerStartupEvent
import org.slf4j.LoggerFactory
import spock.lang.Shared
import spock.lang.Specification
import spock.util.concurrent.PollingConditions


class OracleCloudLoggingAppenderSpec extends Specification {

    @Shared
    OracleCloudAppender logbackOracleAppender

    @Shared
    boolean logbackOracleAppenderStarted

    OracleCloudAppender appender
    LoggerContext context
    PatternLayout layout
    LayoutWrappingEncoder encoder
    OracleCloudLoggingSpec.MockLogging oracleCloudLogsClient

    def setupSpec() {
        // The appender from logback.xml uses the same static logging client as the appenders created here. If it kept
        // running, it would send log lines of other specs to the mock client, or to its emergency appender.
        logbackOracleAppender = findLogbackOracleAppender()
        logbackOracleAppenderStarted = logbackOracleAppender?.started ?: false
        logbackOracleAppender?.stop()
    }

    def cleanupSpec() {
        if (logbackOracleAppenderStarted) {
            logbackOracleAppender.start()
        }
    }

    def setup() {
        context = new LoggerContext()
        layout = new PatternLayout()
        layout.context = context
        layout.pattern = "[%thread] %level %logger{20} - %msg%n%xThrowable"
        layout.start()
        encoder = new LayoutWrappingEncoder()
        encoder.layout = layout
        encoder.start()
        appender = new OracleCloudAppender()
        appender.context = context
        appender.encoder = encoder
        def config = Stub(ApplicationConfiguration) {
            getName() >> Optional.of("my-awesome-app")
        }
        def instance = Mock(EmbeddedServer.class)
        instance.getHost() >> "testHost"
        def serverStartupEvent = new ServerStartupEvent(instance)

        oracleCloudLogsClient = new OracleCloudLoggingSpec.MockLogging()

        new OracleCloudLoggingClient(oracleCloudLogsClient, config, null).onApplicationEvent(serverStartupEvent)

    }

    def cleanup() {
        layout.stop()
        encoder.stop()
        appender.stop()
        OracleCloudLoggingClient.destroy()
    }

    void 'test error queue size less then 0'() {
        when:
        appender.queueSize = -1
        appender.start()

        then:
        def statuses = context.getStatusManager().getCopyOfStatusList()
        statuses.find { it.message == "Queue size must be greater than zero" }
    }

    void 'test error queue size equal to 0'() {
        when:
        appender.queueSize = 0
        appender.start()

        then:
        def statuses = context.getStatusManager().getCopyOfStatusList()
        statuses.find { it.message == "Queue size of zero is deprecated, use a size of one to indicate synchronous processing" }
    }

    void 'test error max batch size less or equal to 0'() {
        when:
        appender.maxBatchSize = 0
        appender.start()

        then:
        def statuses = context.getStatusManager().getCopyOfStatusList()
        statuses.find { it.message == "Max Batch size must be greater than zero" }
    }

    void 'test error publish period less or equal to 0'() {
        when:
        appender.queueSize = 100
        appender.publishPeriod = 0
        appender.start()

        then:
        def statuses = context.getStatusManager().getCopyOfStatusList()
        statuses.find { it.message == "Publish period must be greater than zero" }
    }

    void 'encoder not set'() {
        when:
        appender.queueSize = 100
        appender.publishPeriod = 100
        appender.encoder = null
        appender.start()

        then:
        def statuses = context.getStatusManager().getCopyOfStatusList()
        statuses.find { it.message == "No encoder set for the appender named [null]." }
    }

    void 'log id not set'() {
        when:
        appender.queueSize = 100
        appender.publishPeriod = 100
        appender.setEncoder(new LayoutWrappingEncoder())
        appender.start()

        then:
        def statuses = context.getStatusManager().getCopyOfStatusList()
        statuses.find { it.message == "LogId is not specified in logback configuration it might be fetch from application configuration if available" }
    }

    void 'register multiple emergency appender'() {
        when:
        def logId = "testLogId"
        def mockAppender = new ListAppender()
        mockAppender.name = "MockAppender"
        appender.queueSize = 100
        appender.publishPeriod = 101
        appender.setEncoder(new LayoutWrappingEncoder())
        appender.logId = logId
        appender.addAppender(mockAppender)
        appender.addAppender(mockAppender)

        then:
        def statuses = context.statusManager.getCopyOfStatusList()
        statuses.find { it.message == "One and only one appender may be attached to OracleCloudAppender" }
        statuses.find { it.message == "Ignoring additional appender named [MockAppender]" }
        appender.getAppender("MockAppender") != null
        appender.getAppender("NotExistingOne") == null
        appender.isAttached(mockAppender)
        appender.getEncoder() != null
        appender.getLogId() == logId
        appender.getQueueSize() == 100
        appender.getPublishPeriod() == 101

        appender.detachAndStopAllAppenders()
        !appender.isAttached(mockAppender)
    }

    void 'detach emergency appender by name'() {
        when:
        def mockAppender = new ListAppender()
        mockAppender.name = "MockAppender"
        appender.queueSize = 100
        appender.publishPeriod = 100
        appender.encoder = new LayoutWrappingEncoder()
        appender.logId = "testLogId"
        appender.addAppender(mockAppender)

        then:
        appender.detachAppender("MockAppender")
        !appender.detachAppender("NotExistingOne")
    }

    void 'detach emergency appender by instance'() {
        when:
        def mockAppender = new ListAppender()
        appender.queueSize = 100
        appender.publishPeriod = 100
        appender.encoder = new LayoutWrappingEncoder()
        appender.logId = "testLogId"
        appender.addAppender(mockAppender)

        then:
        appender.detachAppender(mockAppender)
        !appender.detachAppender(mockAppender)
    }

    void 'try to create iterator for emergency appender'() {
        when:
        def mockAppender = new ListAppender()
        appender.queueSize = 100
        appender.publishPeriod = 100
        appender.setEncoder(new LayoutWrappingEncoder())
        appender.logId = "testLogId"
        appender.addAppender(mockAppender)
        appender.iteratorForAppenders()

        then:
        thrown(UnsupportedOperationException)
    }

    void 'custom subject, type and and source of log'() {
        given:
        def testSubject = "testSubject"
        def testType = "testType"
        def testSource = "testSource"
        def testMessage = "testMessage"
        appender.logId = "testLogId"
        PollingConditions conditions = new PollingConditions(timeout: 10, initialDelay: 1.5, factor: 1.25)
        LoggingEvent event = createEvent("name", Level.INFO, testMessage, System.currentTimeMillis())

        when:
        appender.subject = testSubject
        appender.type = testType
        appender.source = testSource
        appender.start()
        appender.doAppend(event)

        then:
        appender.subject == testSubject
        appender.type == testType
        appender.source == testSource
        conditions.eventually {
            oracleCloudLogsClient.putLogsRequestList.size() == 1
        }
        oracleCloudLogsClient.putLogsRequestList.get(0).putLogsDetails.logEntryBatches.get(0).subject == testSubject
        oracleCloudLogsClient.putLogsRequestList.get(0).putLogsDetails.logEntryBatches.get(0).type == testType
        oracleCloudLogsClient.putLogsRequestList.get(0).putLogsDetails.logEntryBatches.get(0).source == testSource

    }

    void 'refreshes configuration after the logging client is reinitialized'() {
        given:
        appender.logId = "fallback-log-id"
        appender.start()
        appender.doAppend(createEvent("name", Level.INFO, "first message", System.currentTimeMillis()))
        def conditions = new PollingConditions(timeout: 10, initialDelay: 1.5, factor: 1.25)
        conditions.eventually {
            oracleCloudLogsClient.putLogsRequestList.size() == 1
        }

        and:
        def replacementLoggingClient = new OracleCloudLoggingSpec.MockLogging()
        def config = Stub(ApplicationConfiguration) {
            getName() >> Optional.of("reconfigured-app")
        }
        def instance = Mock(EmbeddedServer.class)
        instance.getHost() >> "reconfigured-host"
        new OracleCloudLoggingClient(replacementLoggingClient, config, "configured-log-id")
                .onApplicationEvent(new ServerStartupEvent(instance))

        when:
        appender.doAppend(createEvent("name", Level.INFO, "second message", System.currentTimeMillis()))

        then:
        conditions.eventually {
            replacementLoggingClient.putLogsRequestList.size() == 1
        }
        def request = replacementLoggingClient.putLogsRequestList.get(0)
        request.logId == "configured-log-id"
        request.putLogsDetails.logEntryBatches.get(0).source == "reconfigured-host"
        request.putLogsDetails.logEntryBatches.get(0).subject == "reconfigured-app"
        request.putLogsDetails.logEntryBatches.get(0).type == "reconfigured-host.reconfigured-app"
    }

    LoggingEvent createEvent(String name, Level level, String message, Long time) {
        LoggingEvent event = new LoggingEvent()
        event.loggerName = name
        event.level = level
        event.message = message
        if (time != null) {
            event.timeStamp = time
        }
        return event
    }

    private static OracleCloudAppender findLogbackOracleAppender() {
        LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory()
        for (Logger logger : loggerContext.loggerList) {
            def iterator = logger.iteratorForAppenders()
            while (iterator.hasNext()) {
                def appender = iterator.next()
                if (appender.name == 'ORACLE' && appender instanceof OracleCloudAppender) {
                    return (OracleCloudAppender) appender
                }
            }
        }
        return null
    }
}
