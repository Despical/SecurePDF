Feature: Uploading PDFs
  Every upload is checked, sanitized and stored before anyone can open it.

  Scenario: A clean PDF becomes a share link
    When I upload the "clean" PDF
    Then the response status is 201
    And the risk level is "CLEAN"
    And the share link opens the viewer

  Scenario: A malicious PDF is disarmed
    When I upload the "malicious" PDF
    Then the response status is 201
    And the risk level is "DANGEROUS"
    And at least 3 elements were removed

  Scenario: Files that are not PDFs are refused
    When I upload a text file
    Then the response status is 415
    And the error code is "NOT_A_PDF"

  Scenario: Files over the size limit are refused without processing
    Given the maximum file size is 1 MB
    When I upload a 2 MB file
    Then the response status is 413
    And the error code is "FILE_TOO_LARGE"

  Scenario: Retrying with the same idempotency key returns the original result
    When I upload the "clean" PDF with idempotency key "retry-0001"
    And I upload the "clean" PDF with idempotency key "retry-0001"
    Then both responses point to the same document
