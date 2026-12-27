# Buy Now Pay Later Engine

## Functional Requirements

1. Account Provisioneing : System will create a credit account for user based on their credit score, else minimum configureable limit will be assigned.
2. Order Placing: User can pay by BNPL if their account is active and order values is less than available limit. On payment system will give replayment choices to user to select from.
3. Repayment & Allocation : System allow users to query their BNPLs. User can extend BNPLs by paying atleast minimum amount, pay  installment or full pay the BNPL by multiple payment strategies.
4. Overdues : If BNPL is skipped, system will mark that as overdue and late fees will be applied. On multiple exceptions system can flag user as BLACKLISTED or BLOCKED

## Non Functional Requirements

1. Concurrency : The BNPL payments and repayments will be thread safe.
2. Idempotency : All the retries will be idempotent.
3. OCP : System will be highly extensible.

## Entities

### Core Entites

1. Order
2. Credit Account
3. BNPL
4. Repayment
5. Payement

### Enums

1. Account Status
2. BNPL Status
3. Order Payment Status

### Services

1. Order Service
2. BNPL Service
3. Payment Strategy
4. Account Service
5. Repayment Service
6. Repayment Strategy
