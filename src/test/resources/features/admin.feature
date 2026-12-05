Feature: Admin sign-in
  The admin panel locks an account after repeated wrong passwords.

  Scenario: Too many wrong passwords lock the account
    When someone signs in as "owner" with a wrong password 5 times
    Then the last attempt reports the account as locked
    And signing in as "owner" with the right password is still refused

  Scenario: The admin panel needs a session
    When I open "/admin" without signing in
    Then I am sent to the sign-in page

  Scenario: An owner signs in and adds an admin through the forms
    Given an owner "keeper" with the password "a-long-enough-password"
    When "keeper" signs in through the sign-in form with "a-long-enough-password"
    And adds the admin "helper" through the admins page
    Then the response status is 200
    And "helper" is an admin

  Scenario: Changing the password keeps the admin signed in
    Given an owner "changer" with the password "a-long-enough-password"
    When "changer" signs in through the sign-in form with "a-long-enough-password"
    And changes the password from "a-long-enough-password" to "another-long-password"
    Then the account page says "Password changed."
    And only one session of "changer" remains

  Scenario: An admin removes several documents at once
    Given an owner "moderator" with the password "a-long-enough-password"
    When I upload a PDF with 2 pages
    And I upload a PDF with 3 pages
    And "moderator" signs in through the sign-in form with "a-long-enough-password"
    And removes the uploaded documents together from the documents page
    Then the documents page says "2 documents removed."
    And the uploaded documents are removed
