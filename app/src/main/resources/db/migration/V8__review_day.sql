-- The day each review card was last answered, so the review page can say "Review 2 of 5" for today.
-- Only adds a nullable column. Older rows keep NULL, which simply means "not reviewed today".
ALTER TABLE review_card ADD COLUMN reviewed_on DATE;
