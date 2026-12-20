# Builder Bot shared brain server

One small online program that holds **your** OpenRouter key so your friends' Builder Bots can use
the AI brain without their own key. Runs free on Cloudflare Workers (100,000 requests/day free).

What it does:
- Only answers servers that know your **brain password**.
- Only answers Builder Bot requests (anything else is refused).
- Always uses the model you picked (default `anthropic/claude-sonnet-5.5`).
- Stops for the day once everyone together has spent `DAILY_LIMIT` dollars (default $20).

## Set it up (about 10 minutes, all in the browser)

1. Make a free account at **dash.cloudflare.com**.
2. **Storage & Databases → KV → Create** a namespace called `builderbot-usage`.
3. **Workers & Pages → Create → Create Worker** (start from "Hello World"), name it `builderbot-brain`, **Deploy**.
4. Click **Edit code**, delete everything, paste all of `worker.js`, click **Deploy**.
5. Go to the worker's **Settings → Bindings → Add → KV namespace**: variable name `USAGE`, namespace `builderbot-usage`.
6. **Settings → Variables and Secrets → Add**:
   - `OPENROUTER_KEY` — type **Secret** — your OpenRouter key
   - `BOT_PASSWORD` — type **Secret** — make up a long password (20+ random characters)
   - `DAILY_LIMIT` — type Text — `20` (optional)
   - `MODEL` — type Text — `anthropic/claude-sonnet-5.5` (optional)
7. Copy your worker's address, something like `https://builderbot-brain.YOURNAME.workers.dev`.
   Opening it in a browser should show `"ok":true`.

## Point each Minecraft server at it

In the server's `config/builderbot-common.toml`:

```
[ai]
    aiProvider = "openai"
    aiUrl = "https://builderbot-brain.YOURNAME.workers.dev/v1/chat/completions"
    aiApiKey = "YOUR-BRAIN-PASSWORD"
```

Players who just join that server need nothing. Give the address and password only to friends who
host their own worlds. If the password leaks, change `BOT_PASSWORD` in Cloudflare and tell your friends the new one.

Also set a credit limit on the OpenRouter key itself (openrouter.ai → Keys) as a second safety net.
