package com.example.data

import com.example.model.TargetPlatform

enum class ProjectTemplate(
    val id: String,
    val label: String,
    val defaultStack: String,
    val platform: TargetPlatform,
    val summary: String
) {
    EMPTY(
        id = "empty",
        label = "Empty Workspace",
        defaultStack = "Multi-language",
        platform = TargetPlatform.FULL_STACK,
        summary = "Start with an empty file tree."
    ),
    WEB_APP(
        id = "web_app",
        label = "Interactive Web App",
        defaultStack = "HTML / CSS / JavaScript",
        platform = TargetPlatform.WEB,
        summary = "Responsive web page with live in-app preview."
    ),
    FASTAPI_BACKEND(
        id = "fastapi",
        label = "FastAPI REST API",
        defaultStack = "Python / FastAPI / Docker",
        platform = TargetPlatform.BACKEND,
        summary = "Modular REST service with health check and Dockerfile."
    ),
    ANDROID_COMPOSE(
        id = "android_compose",
        label = "Android Compose",
        defaultStack = "Kotlin / Jetpack Compose",
        platform = TargetPlatform.ANDROID,
        summary = "Starter Material 3 screen and ViewModel."
    )
}

data class StarterFile(val path: String, val language: String, val content: String)

fun starterFilesFor(template: ProjectTemplate, projectName: String): List<StarterFile> = when (template) {
    ProjectTemplate.EMPTY -> emptyList()
    ProjectTemplate.WEB_APP -> listOf(
        StarterFile(
            path = "index.html",
            language = "html",
            content = """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>$projectName</title>
                  <style>
                    body { margin: 0; font-family: system-ui, -apple-system, sans-serif; background: #0A0D12; color: #EAF0F7; display: grid; place-items: center; min-height: 100vh; padding: 20px; box-sizing: border-box; }
                    .card { width: 100%; max-width: 420px; background: #121824; border: 1px solid #253042; border-radius: 16px; padding: 24px; }
                    h1 { margin: 0 0 8px; font-size: 22px; color: #38BDF8; }
                    p { margin: 0 0 18px; color: #9FB0C7; font-size: 14px; line-height: 1.5; }
                    button { width: 100%; padding: 12px 16px; border: 0; border-radius: 10px; background: #38BDF8; color: #031B29; font-weight: 700; font-size: 14px; cursor: pointer; }
                    #status { margin-top: 14px; font-family: monospace; font-size: 12px; color: #10B981; }
                  </style>
                </head>
                <body>
                  <div class="card">
                    <h1>$projectName</h1>
                    <p>Built inside Kolistefre AI Studio. Edit this file or tap AI Edit to evolve the app.</p>
                    <button id="actionBtn">Run Interactive Check</button>
                    <div id="status">Ready</div>
                  </div>
                  <script>
                    let count = 0;
                    document.getElementById('actionBtn').addEventListener('click', () => {
                      count += 1;
                      const msg = 'Check #' + count + ' passed at ' + new Date().toLocaleTimeString();
                      document.getElementById('status').textContent = msg;
                      console.log(msg);
                    });
                  </script>
                </body>
                </html>
            """.trimIndent()
        ),
        StarterFile(
            path = "README.md",
            language = "markdown",
            content = "# $projectName\n\nInteractive web project scaffolded by Kolistefre AI.\n\n- Open `index.html` and tap **Preview** to run it live.\n- Use **AI Edit** to add features, styles, or debug scripts.\n"
        )
    )
    ProjectTemplate.FASTAPI_BACKEND -> listOf(
        StarterFile(
            path = "app/main.py",
            language = "python",
            content = """
                from fastapi import FastAPI
                from pydantic import BaseModel

                app = FastAPI(title="$projectName")

                class PromptRequest(BaseModel):
                    prompt: str

                @app.get("/health")
                def health_check():
                    return {"status": "ok", "service": "$projectName"}

                @app.post("/v1/echo")
                def echo_prompt(payload: PromptRequest):
                    return {"received": payload.prompt.strip()}
            """.trimIndent()
        ),
        StarterFile(
            path = "requirements.txt",
            language = "text",
            content = "fastapi>=0.115.0\nuvicorn[standard]>=0.30.0\npydantic>=2.9.0\n"
        ),
        StarterFile(
            path = "Dockerfile",
            language = "dockerfile",
            content = """
                FROM python:3.12-slim
                WORKDIR /srv/app
                COPY requirements.txt .
                RUN pip install --no-cache-dir -r requirements.txt
                COPY app ./app
                RUN useradd -m runner
                USER runner
                EXPOSE 8000
                CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
            """.trimIndent()
        )
    )
    ProjectTemplate.ANDROID_COMPOSE -> listOf(
        StarterFile(
            path = "MainScreen.kt",
            language = "kotlin",
            content = """
                package com.kolistefre.app

                import androidx.compose.foundation.layout.*
                import androidx.compose.material3.*
                import androidx.compose.runtime.*
                import androidx.compose.ui.Modifier
                import androidx.compose.ui.unit.dp

                @Composable
                fun MainScreen(modifier: Modifier = Modifier) {
                    var count by remember { mutableIntStateOf(0) }
                    Column(
                        modifier = modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("$projectName", style = MaterialTheme.typography.headlineMedium)
                        Text("Tap count: ${'$'}count", style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { count++ }) {
                            Text("Increment")
                        }
                    }
                }
            """.trimIndent()
        )
    )
}
