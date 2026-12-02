Feature: Retention
  Files are deleted from disk after their time is up, but the link id stays
  reserved forever so it can never point to someone else's document.

  Scenario: An expired document keeps its id but loses its file
    Given an uploaded document that expired yesterday
    When the retention job runs
    Then the document status is "EXPIRED"
    And its file is gone from disk
    And the share link answers with status 410
