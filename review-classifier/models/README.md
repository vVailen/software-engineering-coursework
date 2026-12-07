# Model files

The assignment text includes `ReviewClassifier.java`, but the actual `sentiment_v1.bin` binary is not included in the provided source snippet.

The project therefore starts in `demo` mode by default. It uses a small configurable Russian-language weight map from `application.yml` to demonstrate the complete HTTP and architecture flow. **This demo lexicon is not the original trained model and does not claim 89% accuracy.**

To use the actual model file:

1. Obtain the trusted `sentiment_v1.bin` from the course / Data Science team.
2. Place it in this directory (the binary is ignored by Git by default).
3. Set `REVIEW_MODEL_TYPE=serialized`.
4. Set `MODEL_PATH=./models/sentiment_v1.bin`.
5. Start the application.

The serialized file must contain a Java-serialized `HashMap<String, Double>`, matching the data structure used by the supplied prototype. Deserialization is restricted with an `ObjectInputFilter`; only trusted model artifacts should be used.
