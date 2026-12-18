local key = KEYS[1]
local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local member = ARGV[4]

-- 删除 60 秒以前的提交记录
redis.call('ZREMRANGEBYSCORE', key, 0, now - window)

-- 统计窗口内已经提交几次
local count = redis.call('ZCARD', key)
if count >= limit then
    return 0
end

-- 记录本次提交
redis.call('ZADD', key, now, member)

-- 整个 Key 在 70 秒后自动过期
redis.call('PEXPIRE', key, window + 10000)

return 1
