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
