-- Token-bucket rate limiter, executed ATOMICALLY inside Redis.
-- KEYS[1] = bucket key (per client)
-- ARGV[1] = refill rate (tokens/second)
-- ARGV[2] = bucket capacity
-- ARGV[3] = now (epoch millis)
-- Returns 1 if the request is allowed, 0 if throttled.
local key      = KEYS[1]
local rate     = tonumber(ARGV[1])
local capacity = tonumber(ARGV[2])
local now      = tonumber(ARGV[3])

local data   = redis.call('HMGET', key, 'tokens', 'ts')
local tokens = tonumber(data[1])
local ts     = tonumber(data[2])

if tokens == nil then
  tokens = capacity
  ts = now
end

-- refill proportionally to elapsed time, capped at capacity
local elapsed = math.max(0, now - ts) / 1000.0
tokens = math.min(capacity, tokens + elapsed * rate)

local allowed = 0
if tokens >= 1 then
  tokens = tokens - 1
  allowed = 1
end

redis.call('HMSET', key, 'tokens', tokens, 'ts', now)
redis.call('PEXPIRE', key, 60000)
return allowed
