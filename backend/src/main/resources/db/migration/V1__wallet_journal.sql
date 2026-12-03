CREATE TABLE wallet (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    handle varchar(32) UNIQUE NOT NULL,
    password_hash text,
    balance bigint NOT NULL DEFAULT 0,
    CHECK (balance >= 0 OR handle = '@treasury')
);
INSERT INTO wallet(handle) VALUES ('@treasury'), ('demo-store');

CREATE TABLE transfer (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    sender uuid NOT NULL REFERENCES wallet,
    recipient uuid NOT NULL REFERENCES wallet,
    amount bigint NOT NULL CHECK (amount BETWEEN 1 AND 100000000),
    request_key uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    CHECK (sender <> recipient),
    UNIQUE(sender, request_key)
);
CREATE INDEX transfer_sender_time ON transfer(sender, created_at DESC);
CREATE INDEX transfer_recipient_time ON transfer(recipient, created_at DESC);

-- The amount is stored once. Both postings therefore always have equal magnitude.
CREATE VIEW ledger_entry AS
SELECT id AS transfer_id, sender AS wallet_id, -amount AS delta FROM transfer
UNION ALL
SELECT id, recipient, amount FROM transfer;

CREATE FUNCTION reject_journal_edit() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Transfers are immutable';
END $$;
CREATE TRIGGER immutable_transfer BEFORE UPDATE OR DELETE ON transfer
FOR EACH ROW EXECUTE FUNCTION reject_journal_edit();

-- All application postings (including the opening grant) enter here.
CREATE FUNCTION post_transfer(src uuid, dest uuid, units bigint, idem uuid)
RETURNS uuid LANGUAGE plpgsql AS $$
DECLARE
    prior transfer%ROWTYPE;
    result uuid;
BEGIN
    IF src = dest THEN RAISE EXCEPTION USING ERRCODE='P1001', MESSAGE='Self transfer'; END IF;
    IF dest IS NULL OR (SELECT handle FROM wallet WHERE id=dest) = '@treasury' THEN
        RAISE EXCEPTION USING ERRCODE='P1002', MESSAGE='Unknown recipient';
    END IF;
    PERFORM id FROM wallet WHERE id IN (src,dest) ORDER BY id FOR UPDATE;
    SELECT * INTO prior FROM transfer WHERE sender=src AND request_key=idem;
    IF FOUND THEN
        IF prior.amount <> units OR prior.recipient <> dest THEN
            RAISE EXCEPTION USING ERRCODE='P1003', MESSAGE='Key already used for a different request';
        END IF;
        RETURN prior.id;
    END IF;
    UPDATE wallet SET balance=balance-units WHERE id=src AND (balance>=units OR handle='@treasury');
    IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='P1004', MESSAGE='Insufficient balance'; END IF;
    UPDATE wallet SET balance=balance+units WHERE id=dest;
    INSERT INTO transfer(sender,recipient,amount,request_key) VALUES(src,dest,units,idem) RETURNING id INTO result;
    RETURN result;
END $$;
