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

  Scenario: The uploader changes how the link is shared
    When I upload the "clean" PDF
    And I change the sharing to 3 days, one-time, with password "letmein"
    Then the response status is 200
    And the link is one-time and password protected
    When someone without the delete token changes the sharing
    Then the response status is 403

  Scenario: The uploader removes and reorders pages for everyone
    When I upload a PDF with 3 pages
    And I keep pages "3,1" for everyone
    Then the response status is 200
    And the shared file has 2 pages
    And only the uploader still gets all 3 pages
    When someone without the delete token keeps pages "1"
    Then the response status is 403
    When I bring every page back
    Then the response status is 200
    And the shared file has 3 pages

  Scenario: A visitor who changes a view only link gets a copy of their own
    When I upload a PDF with 3 pages
    And I keep pages "3,1" for everyone
    And a visitor keeps pages "1"
    Then the response status is 200
    And the visitor got a copy with 1 pages
    And the original link still has 2 pages
    When the copy's owner keeps pages "2,1"
    Then the response status is 400

  Scenario: A visitor's mark on a view only link goes into a copy that keeps it
    When I upload a PDF with 3 pages
    And I keep pages "3,1" for everyone
    And a visitor marks page 2 of the link
    Then the response status is 200
    And the visitor got a copy with 2 pages
    And the copy's page carries the mark
    When the copy's owner removes every mark
    Then the response status is 204
    And the copy's page carries no marks
    When the uploader tries to keep marks on the original
    Then the response status is 403

  Scenario: A visitor changes an editable link for everyone
    When I upload a PDF with 3 pages
    And I keep pages "3,1" for everyone
    And I let visitors edit the pages
    And a visitor keeps pages "1"
    Then the response status is 200
    And no copy was made
    And the shared file has 1 pages

  Scenario: SecurePDF takes the open action out of the fake virus
    When I download the fake virus in "tr"
    Then it is a 1 page PDF
    And it opens the pwned page when opened
    When I upload the fake virus
    Then the response status is 201
    And at least 1 elements were removed
