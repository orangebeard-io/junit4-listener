package io.orangebeard.listener;

import io.orangebeard.client.OrangebeardProperties;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import io.orangebeard.client.entity.StartV3TestRun;
import io.orangebeard.client.entity.suite.StartSuite;
import io.orangebeard.client.entity.test.TestStatus;
import io.orangebeard.client.v3.OrangebeardAsyncV3Client;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.runner.Description;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class OrangebeardListenerTest {
    @Mock
    private OrangebeardAsyncV3Client orangebeardClient;

    @Mock
    private OrangebeardProperties orangebeardProperties;

    @InjectMocks
    private OrangebeardListener orangebeardListener;

    @Test
    public void when_a_run_is_started_on_the_listener_then_a_run_is_started_on_the_client() {
        Description description = Description.createSuiteDescription("Suite Description");
        when(orangebeardProperties.getTestSetName()).thenReturn("TestSetName");
        when(orangebeardProperties.getDescription()).thenReturn("Description");
        when(orangebeardProperties.getAttributes()).thenReturn(new HashSet<>());
        ArgumentCaptor<StartV3TestRun> captor = ArgumentCaptor.forClass(StartV3TestRun.class);

        orangebeardListener.testRunStarted(description);

        verify(orangebeardClient).startTestRun(captor.capture());

        assertThat(captor.getValue().getTestSetName()).isEqualTo("TestSetName");
        assertThat(captor.getValue().getDescription()).isEqualTo("Description");
        assertThat(captor.getValue().getAttributes()).isEmpty();
    }

    @Test
    public void when_a_suite_is_started_on_the_listener_then_an_item_is_started_on_the_client() {
        Description runDescription = Description.createSuiteDescription("Run Description");
        UUID testRunUUID = UUID.fromString("49e7186d-e14d-4eeb-bc29-e36279d3b628");
        when(orangebeardClient.startTestRun(any())).thenReturn(testRunUUID);
        when(orangebeardClient.startSuite(any())).thenReturn(List.of(UUID.randomUUID()));

        Description suiteDescription = Description.createSuiteDescription("Suite Description");
        ArgumentCaptor<StartSuite> captor = ArgumentCaptor.forClass(StartSuite.class);

        orangebeardListener.testRunStarted(runDescription);
        orangebeardListener.testSuiteStarted(suiteDescription);

        verify(orangebeardClient).startSuite(captor.capture());
        assertThat(captor.getValue().getTestRunUUID()).isEqualTo(testRunUUID);
        assertThat(captor.getValue().getSuiteNames().get(0)).isEqualTo("Suite Description");
    }

    @Test
    public void when_a_suite_is_started_and_not_finished_it_will_not_be_started_again() {
        // When the Suite is in the "suites" map, an attempt to start it again will skip the "start" command.
        when(orangebeardClient.startSuite(any())).thenReturn(List.of(UUID.randomUUID()));
        Description suiteDescription = Description.createSuiteDescription("Suite");

        orangebeardListener.testSuiteStarted(suiteDescription);
        orangebeardListener.testSuiteStarted(suiteDescription);

        verify(orangebeardClient, times(1)).startSuite(any());
    }

    @Test
    public void tests_with_the_same_name_in_different_classes_are_kept_apart() {
        // classes can run at the same time
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(orangebeardClient.startTest(any())).thenReturn(first, second);
        Description inA = Description.createTestDescription("ClassA", "works");
        Description inB = Description.createTestDescription("ClassB", "works");

        orangebeardListener.testStarted(inA);
        orangebeardListener.testStarted(inB);
        orangebeardListener.testFailure(new Failure(inA, new AssertionError("only A fails")));
        orangebeardListener.testFinished(inA);
        orangebeardListener.testFinished(inB);

        verify(orangebeardClient, times(1)).finishTest(eq(first), argThat(finish -> finish.getStatus() == TestStatus.FAILED));
        verify(orangebeardClient, times(1)).finishTest(eq(second), argThat(finish -> finish.getStatus() == TestStatus.PASSED));
        verify(orangebeardClient, times(2)).finishTest(any(), any());
    }

    @Test
    public void a_test_with_a_failed_assumption_is_skipped_and_not_passed() {
        UUID test = UUID.randomUUID();
        when(orangebeardClient.startTest(any())).thenReturn(test);
        Description description = Description.createTestDescription("ClassA", "assumes");

        orangebeardListener.testStarted(description);
        orangebeardListener.testAssumptionFailure(new Failure(description, new AssertionError("not here")));
        orangebeardListener.testFinished(description);

        verify(orangebeardClient, times(1)).finishTest(eq(test), argThat(finish -> finish.getStatus() == TestStatus.SKIPPED));
        verify(orangebeardClient, times(1)).finishTest(any(), any());
    }

    @Test
    public void a_run_is_finished_once_and_not_used_after_that() {
        UUID firstRun = UUID.randomUUID();
        UUID secondRun = UUID.randomUUID();
        when(orangebeardClient.startTestRun(any())).thenReturn(firstRun, secondRun);
        Description run = Description.createSuiteDescription("Run");

        orangebeardListener.testRunStarted(run);
        orangebeardListener.testRunFinished(new Result());
        orangebeardListener.onShutdown();
        orangebeardListener.testRunStarted(run);
        orangebeardListener.onShutdown();

        verify(orangebeardClient, times(1)).finishTestRun(eq(firstRun), any());
        verify(orangebeardClient, times(1)).finishTestRun(eq(secondRun), any());
        verify(orangebeardClient, times(2)).finishTestRun(any(), any());
    }
}
