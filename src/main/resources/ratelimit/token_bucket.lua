-- Token bucket, evaluated atomically inside Redis: no other command runs while a script runs, so
-- two app instances can never both spend the last token.
--
-- KEYS[1]  bucket key, e.g. rate_limit:user:42 (a hash with fields tokens and ts)
-- ARGV[1]  capacity: the most tokens a bucket holds (= the largest burst allowed)
-- ARGV[2]  refill rate in tokens per second (= the sustained request rate allowed)
-- ARGV[3]  now, in epoch milliseconds (passed in, so the script is deterministic and testable)
-- Returns  { allowed (1 or 0), tokens left (rounded down), milliseconds until the next token }

local capacity = tonumber(ARGV[1])
local rate = tonumber(ARGV[2])
local now = tonumber(ARGV[3])

local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(bucket[1])
local ts = tonumber(bucket[2])
if tokens == nil or ts == nil then
  tokens = capacity -- a new caller starts with a full bucket
  ts = now
end

-- Refill for the time that passed since the last request, never above capacity.
tokens = math.min(capacity, tokens + math.max(0, now - ts) * rate / 1000)

local allowed = 0
local retry_after = 0
if tokens >= 1 then
  tokens = tokens - 1
  allowed = 1
else
  retry_after = math.ceil((1 - tokens) * 1000 / rate)
end

redis.call('HSET', KEYS[1], 'tokens', tokens, 'ts', math.max(ts, now))
-- An idle bucket is full again after capacity / rate seconds; after that it can simply disappear.
redis.call('PEXPIRE', KEYS[1], math.ceil(capacity * 1000 / rate))
return { allowed, math.floor(tokens), retry_after }
