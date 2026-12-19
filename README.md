# Smart Npc

A Minecraft Mod that adds AI NPCs Play Minecraft Like a Real Player.

## Use an existing Ollama model

1. On the Minecraft server host, start Ollama (`ollama serve` if it is not already running). Run `ollama list` and confirm that `curl http://127.0.0.1:11434/v1/models` lists the exact model ID, including its tag.
2. In the server's `config/smart_npc/ai.json`, use the following settings. Replace the ID if your installed model has a different name.

```json
{
  "enabled": true,
  "externalRuntime": true,
  "endpoint": "http://127.0.0.1:11434",
  "modelId": "qwen3.5:4b"
}
```

3. Enable NPC chat in the server configuration and start or restart Minecraft. Check the server log for the AI ready message, then talk to a nearby NPC. In AI settings, select Legacy chat and then the tagged model to exercise reload. SmartNPC verifies model discovery and a structured chat reply at startup. External mode requires no SmartNPC GGUF download or catalog entry.

### Remote endpoints and authentication

A remote endpoint receives game context, including player dialogue and NPC information. To use a trusted LAN or hosted server, explicitly enable `allowRemoteEndpoint` in the server configuration. Use the origin only, without credentials, API paths, query strings or fragments. Redirects are disabled.

```json
{
  "enabled": true,
  "externalRuntime": true,
  "allowRemoteEndpoint": true,
  "endpoint": "https://ollama.example.org",
  "modelId": "llama3.2:latest",
  "bearerTokenEnv": "SMARTNPC_OLLAMA_TOKEN"
}
```

For authentication, set the named environment variable in the Minecraft server process environment before launch. The example name is a placeholder. Both discovery and chat use the token. Remote authentication requires HTTPS. Omit `bearerTokenEnv` for an endpoint that accepts unauthenticated requests.

## License & Use
GNU GENERAL PUBLIC LICENSE

## Notices
See `NOTICE.md` for credits and third-party notices.