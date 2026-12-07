# API examples

## Critical review

Request:

```http
POST /api/v1/reviews/classify HTTP/1.1
Host: localhost:8080
Content-Type: application/json

{
  "reviewId": "review-001",
  "rating": 1,
  "text": "Товар пришёл с браком и сломался через день"
}
```

Response: `202 Accepted`

```json
{
  "reviewId": "review-001",
  "sentiment": "negative",
  "score": -4.5,
  "critical": true,
  "criticalReason": "LOW_RATING",
  "qualityNotificationStatus": "QUEUED",
  "modelVersion": "sentiment_v1-demo",
  "processedAt": "2026-12-07T10:15:00Z"
}
```

## Non-critical review

Request:

```json
{
  "reviewId": "review-002",
  "rating": 5,
  "text": "Хороший товар, отличное качество"
}
```

Response: `200 OK`, `critical=false`, `qualityNotificationStatus=NOT_REQUIRED`.

## Request encoding

The request body is UTF-8 JSON. A client that sends Cyrillic in a single-byte encoding replaces every Cyrillic letter with `?` before the request reaches the server (Windows PowerShell 5.1 does this to a string body when `Content-Type` has no `charset`). Such a text contains no vocabulary word, so the model legitimately returns `score: 0.0` and `sentiment: negative`, and the server logs `review_text_has_no_letters` for it.

Correct PowerShell 5.1 call:

```powershell
Invoke-RestMethod -Uri http://localhost:8080/api/v1/reviews/classify -Method Post `
  -ContentType 'application/json; charset=utf-8' `
  -Body '{"reviewId":"review-002","rating":5,"text":"Отличный товар, очень понравился, рекомендую"}'
```

Correct `curl.exe` call (body file saved as UTF-8):

```powershell
curl.exe -i -X POST http://localhost:8080/api/v1/reviews/classify -H "Content-Type: application/json" --data-binary "@request.json"
```

A body with genuinely invalid UTF-8 bytes is rejected with `400 Bad Request` and `code=INVALID_JSON`.

## Validation error

Request with `rating=6` returns `400 Bad Request` and `code=VALIDATION_ERROR`.
