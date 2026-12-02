import { Agent } from "@cline/sdk";

const endpoint = process.argv[2];
if (!/^http:\/\/127\.0\.0\.1:[0-9]+\/v1$/.test(endpoint ?? "")) {
  throw new Error("LOOPBACK_REQUIRED");
}
const prompt = "Return exactly FREE_CLINE_SDK_OK and nothing else.";
const expected = "FREE_CLINE_SDK_OK";
try {
  const agent = new Agent({
    providerId: "openai-compatible",
    modelId: "kilo-auto/free",
    apiKey: "local-smoke-not-a-secret",
    baseUrl: endpoint,
    systemPrompt: "Read-only connectivity test. Do not call tools.",
    tools: [],
    maxIterations: 1,
  });
  const result = await agent.run(prompt);
  const output = result.outputText ?? result.text;
  if (typeof output !== "string" || output.trim() !== expected) {
    console.error("SDK_OUTPUT_MISMATCH");
    process.exitCode = 1;
  } else {
    console.log("SDK_EXACT_RESPONSE_OK");
  }
} catch (error) {
  // Do not dump provider requests, credentials or arbitrary response bodies.
  const message = String(error?.message ?? "").toLowerCase();
  const categories = [
    ["model", /model|catalog/], ["provider", /provider|configuration/],
    ["connection", /connect|fetch|network|timeout/], ["auth", /401|auth|api key/],
    ["protocol", /stream|parse|json|response/],
  ].filter(([, pattern]) => pattern.test(message)).map(([name]) => name);
  console.error("SDK_ERROR_CATEGORIES", JSON.stringify(categories));
  process.exitCode = 1;
}
