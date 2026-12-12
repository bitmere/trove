## ADDED Requirements

### Requirement: Reliable poster display

The app SHALL reuse compatible poster work where practical and recover when an artwork candidate cannot be displayed. Poster failures SHALL not block opening details or playing a file.

#### Scenario: A poster request fails

- **WHEN** an artwork request fails
- **THEN** the UI continues to show a usable placeholder or existing image
- **AND** the app may attempt a viable alternative without repeatedly retrying the same failure during scrolling
