-- Money out uses the same tables, so one provider transaction can never count in both directions.
ALTER TABLE requests ADD COLUMN direction TEXT NOT NULL DEFAULT 'in' CHECK (direction IN ('in', 'out'));
