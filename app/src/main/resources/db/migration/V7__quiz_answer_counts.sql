-- How many questions each onboarding check asked and how many the learner got right, for the grade panel.
-- Only adds nullable columns. Older rows keep NULL, and the panel works their counts out from the stored score.
ALTER TABLE quiz_attempt ADD COLUMN correct INT;
ALTER TABLE quiz_attempt ADD COLUMN answered INT;
