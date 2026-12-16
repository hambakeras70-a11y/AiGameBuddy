# AiGameBuddy Gemini Vision Proxy (Cloudflare Workers)

This Worker translates the Android app's OpenAI-compatible multimodal request into Gemini `generateContent` and translates the decision back to the response shape currently consumed by `GameControlService`.

## Secrets (never commit values)
Configure these with the Cloudflare dashboard or Wrangler secrets:
- `GEMINI_API_KEY`: Gemini API key.
- `APP_ACCESS_TOKEN`: long random bearer token used to restrict access to the proxy.

Optional variable:
- `GEMINI_MODEL`: defaults to `gemini-2.5-flash`.

## Deploy
1. Install Wrangler and authenticate with your Cloudflare account.
2. From this directory run `npx wrangler secret put GEMINI_API_KEY`.
3. Run `npx wrangler secret put APP_ACCESS_TOKEN` and provide a long random token.
4. Run `npx wrangler deploy`.
5. Set the deployed HTTPS Worker URL as the app's `VISION_API_ENDPOINT`.

## Android integration still required
The current Android client does not yet send the proxy bearer token. Before enabling this Worker, add a runtime token setting stored using Android Keystore-backed encrypted preferences and send `Authorization: Bearer <token>`. Do not put either secret in BuildConfig, Gradle properties committed to source, or the APK. The proxy rejects requests without a valid token.

## Request/response
Request body is the current OpenAI-compatible payload with a user message containing a text part and a data URL image part. Success response is:
```json
{ "choices": [{ "message": { "role": "assistant", "content": "{\\"action\\":\\"wait\\",\\"reason\\":\\"...\\"}" } }] }
```
Errors return a non-2xx status and a small JSON error object. Android must treat all errors as `wait`.

## Safety notes
- The Worker pins the model server-side; it does not trust a model name supplied by the APK.
- Only `tap`, `swipe`, and `wait` are accepted.
- Tap coordinates must be normalized to 0..1; swipe direction must be left or right.
- Provider/API credentials are never returned to the client.
- Configure Cloudflare-side rate limiting and monitor usage before sharing the endpoint.
