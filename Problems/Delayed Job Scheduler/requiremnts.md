# Delayed Job Scheduler

## Functional Requirements

1. Client can publish events and their run policy and system will trigger the events at the mentioned time in policy.
2. System will continously keep on checking about the events that needs to be run and enque them based on their priority.
3. System will handle retries for 5 times if the event fails otherwise move it to a dead letter queue.
4. System will manage the idempotency of the events. 
5. Queue will assign the jobs to the  event handler and continue polling across the events.

## Non Functional Requirements

1. All events will run on pool of threads, no event shall block queue.
2. All the event operation will be thread safe.
3. The Retries and event hand off strategies will be extensible.
