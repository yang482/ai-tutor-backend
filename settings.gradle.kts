rootProject.name = "ai-tutor-backend"

include(
    ":app:learning",
    ":app:admin",
    ":app:db-migration",
    ":context:account",
    ":context:catalog",
    ":context:learning",
    ":shared:persistence",
    ":shared:web",
    ":adapter:ai",
    ":adapter:image",
    ":adapter:storage",
    "system-tests",
)
