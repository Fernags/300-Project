import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class Main extends Application {
    private final TextField title = new TextField();
    private final VBox questionList = new VBox(18);
    private final List<QuestionForm> forms = new ArrayList<>();
    private final List<Quiz> savedQuizzes = new ArrayList<>();
    private final Map<String, Set<Quiz>> keptQuizzes = new HashMap<>();
    private final List<Course> courses = new ArrayList<>();
    private Course draftCourse;
    private final QuizStorage storage = new QuizStorage();
    private boolean storageAvailable = true;
    private final Map<String, Folder> resultFolders = new HashMap<>();
    private final Label status = new Label();
    private final Label count = new Label("My quizzes: 0");
    private boolean dirty;
    private boolean takingQuiz;
    private QuizResult pendingResult;
    private final Map<String, User> resultOwners = new HashMap<>();
    private final AccountStorage accounts = new AccountStorage();
    private final List<User> previousProfiles = List.of(
            new User("student-1", "Student 1", "student"),
            new User("student-2", "Student 2", "student"),
            new User("teacher-1", "Teacher", "teacher"));
    private User activeUser;
    private Scene quizScene;
    private final Label signedInAs = new Label();
    private final Label signedInRole = new Label();
    private BorderPane root;
    private ScrollPane creationView;
    private VBox creationFooter;
    private Stage window;

    public static void main(String[] args) { launch(args); }

    @Override public void start(Stage stage) {
        window = stage;
        IOException loadFailure = null;
        try {
            QuizStorage.Library library = storage.loadLibrary();
            savedQuizzes.addAll(library.quizzes());
            keptQuizzes.putAll(library.keptQuizzes());
            courses.addAll(library.courses());
            for (QuizResult result : library.results()) {
                resultFolder(result.getStudent()).saveResult(result);
            }
        } catch (IOException ex) {
            storageAvailable = false;
            loadFailure = ex;
        }

        Label brand = new Label("Quiz Maker / Study assistant");
        brand.setStyle("-fx-font-size: 22px; -fx-font-weight: bold; -fx-text-fill: #176b5c;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button myQuizzes = new Button("My quizzes");
        myQuizzes.setOnAction(e -> {
            if (confirmDiscard()) { reset(); showQuizzes(""); }
        });

        Button logout = new Button("Log out");
        logout.setOnAction(e -> {
            if (!confirmDiscard()) return;
            reset();
            takingQuiz = false;
            activeUser = null;
            showLogin(false);
        });
        Button myResults = new Button("My Results");
        myResults.setOnAction(e -> {
            if (confirmDiscard()) { reset(); showMyResults(); }
        });
        Button courseMenu = new Button("Courses");
        courseMenu.setOnAction(e -> {
            if (confirmDiscard()) { reset(); showCourses(""); }
        });
        signedInRole.setStyle("-fx-text-fill: #176b5c; -fx-font-weight: bold;");
        VBox account = new VBox(2, signedInAs, signedInRole);
        HBox header = new HBox(12, brand, spacer, account, myQuizzes, courseMenu, myResults, logout);
        header.setPadding(new Insets(24));

        Label heading = new Label("Create quiz");
        heading.setStyle("-fx-font-size: 32px; -fx-font-weight: bold;");
        title.setPromptText("Enter quiz title");
        title.setAccessibleText("Quiz title");
        title.textProperty().addListener((o, a, b) -> dirty = true);
        Button add = new Button("+ Add question");
        add.setOnAction(e -> addQuestion());
        VBox content = new VBox(18, heading,
                new Label("Build your questions and choose one correct answer for each."),
                new Label("Quiz title"), title, questionList, add);
        content.setPadding(new Insets(28));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        Button save = new Button("Save quiz");
        save.setStyle("-fx-background-color: #176b5c; -fx-text-fill: white;");
        save.setOnAction(e -> saveQuiz());
        Button cancel = new Button("Cancel");
        cancel.setOnAction(e -> {
            if (confirmDiscard()) { reset(); message("Draft cleared.", false); }
        });
        status.setWrapText(true);
        VBox footer = new VBox(12, new HBox(12, save, cancel), status,
                new Label(quizStorageLabel()));
        footer.setPadding(new Insets(24));
        creationView = scroll;
        creationFooter = footer;
        root = new BorderPane(scroll, header, null, footer, null);
        root.setStyle("-fx-font-family: Arial; -fx-font-size: 15px; -fx-base: white; -fx-background-color: #f4f8f6;");
        reset();
        quizScene = new Scene(root, 960, 780);
        showLogin(false);
        stage.setMinWidth(700);
        stage.setMinHeight(550);
        stage.setOnCloseRequest(e -> { if (!confirmDiscard()) e.consume(); });
        stage.show();
        if (loadFailure != null) {
            showStorageError("Unable to load saved quizzes",
                    "Local saving is unavailable for this session. " + storageErrorDetail(loadFailure));
        }
    }

    private void showLogin(boolean signingUp) {
        window.setTitle(signingUp ? "Quiz Maker - Sign up" : "Quiz Maker - Log in");
        TextField username = new TextField();
        username.setPromptText("Username");
        username.setAccessibleText("Username");
        PasswordField password = new PasswordField();
        password.setPromptText("Password");
        password.setAccessibleText("Password");
        Label feedback = new Label();
        feedback.setWrapText(true);
        feedback.setStyle("-fx-text-fill: #a52a2a;");
        Label heading = new Label(signingUp ? "Create an account" : "Log in to Quiz Maker");
        heading.setStyle("-fx-font-size: 28px; -fx-font-weight: bold;");
        VBox form = new VBox(12, heading, username, password);
        form.setMaxWidth(400);
        form.setPadding(new Insets(24));

        ComboBox<String> accountType = new ComboBox<>();
        Map<String, User> imports = new HashMap<>();
        if (signingUp) {
            accountType.getItems().addAll("Student", "Teacher");
            accountType.setValue("Student");
            accountType.setAccessibleText("Account type");
            try {
                for (User profile : previousProfiles) {
                    if (!hasPreviousData(profile) || accounts.isClaimed(profile)) continue;
                    String option = "Keep existing " + profile.getName() + " data";
                    imports.put(option, profile);
                    accountType.getItems().add(option);
                }
            } catch (IOException ex) {
                feedback.setText(storageErrorDetail(ex));
            }
            form.getChildren().addAll(new Label("Account type"), accountType,
                    new Label("Use at least 8 characters for your password."));
        }

        Button submit = new Button(signingUp ? "Sign up" : "Log in");
        submit.setDefaultButton(true);
        submit.setOnAction(e -> {
            char[] secret = password.getText().toCharArray();
            try {
                User user;
                if (signingUp) {
                    String type = accountType.getValue();
                    user = accounts.signUp(username.getText(), secret,
                            "Teacher".equals(type) ? "teacher" : "student", imports.get(type));
                } else {
                    user = accounts.logIn(username.getText(), secret);
                    if (user == null) {
                        feedback.setText("Incorrect username or password.");
                        return;
                    }
                }
                activeUser = user;
                signedInAs.setText(user.getName());
                signedInRole.setText("teacher".equals(user.getRole()) ? "Teacher" : "Student");
                reset();
                window.setScene(quizScene);
                showQuizzes("");
            } catch (IOException | IllegalArgumentException ex) {
                feedback.setText(ex.getMessage());
            } finally {
                Arrays.fill(secret, '\0');
                password.clear();
            }
        });
        Button change = new Button(signingUp ? "Back to log in" : "Sign up");
        change.setOnAction(e -> showLogin(!signingUp));
        form.getChildren().addAll(new HBox(10, submit, change), feedback);
        StackPane page = new StackPane(form);
        page.setStyle("-fx-font-family: Arial; -fx-font-size: 15px; -fx-background-color: #f4f8f6;");
        window.setScene(new Scene(page, 960, 780));
        username.requestFocus();
    }

    private boolean hasPreviousData(User profile) {
        String id = profile.getUserId();
        return savedQuizzes.stream().anyMatch(quiz -> quiz.isOwnedBy(profile))
                || keptQuizzes.containsKey(id) || resultOwners.containsKey(id);
    }

    private void showQuizzes(String confirmation) {
        showQuizList(confirmation, false);
    }

    private void showQuizList(String confirmation, boolean browsing) {
        takingQuiz = false;
        boolean student = "student".equalsIgnoreCase(activeUser.getRole());
        Set<Quiz> kept = keptQuizzes.getOrDefault(activeUser.getUserId(), Set.of());
        List<Quiz> personal = savedQuizzes.stream()
                .filter(q -> q.isOwnedBy(activeUser) || (canAccessQuiz(q) && kept.contains(q)))
                .toList();
        List<Quiz> visible = browsing
                ? savedQuizzes.stream().filter(q -> q.isVisibleTo(activeUser) && !q.isOwnedBy(activeUser) && !isCourseQuiz(q)).toList()
                : personal;
        count.setText("My quizzes: " + personal.size());
        String page = browsing ? "Browse teacher quizzes" : "My quizzes";
        Label heading = new Label(activeUser.getName() + " - " + page);
        heading.setStyle("-fx-font-size: 32px; -fx-font-weight: bold;");
        Label notice = new Label(confirmation);
        notice.setWrapText(true);
        notice.setStyle("-fx-text-fill: #176b5c;");
        Button create = new Button("+ Create quiz");
        create.setOnAction(e -> openQuizEditor(null));
        VBox list = new VBox(16, heading, count, create);
        if (student) {
            Button changeList = new Button(browsing ? "Back to My Quizzes" : "Browse teacher quizzes");
            changeList.setOnAction(e -> showQuizList("", !browsing));
            list.getChildren().add(changeList);
        }
        list.setPadding(new Insets(28));
        if (!confirmation.isBlank()) list.getChildren().add(notice);
        if (visible.isEmpty()) {
            Label empty = new Label(browsing ? "No teacher quizzes available."
                    : student ? "Create a quiz or browse teacher quizzes to save one."
                    : "No quizzes yet. Create your first quiz to get started.");
            empty.setWrapText(true);
            list.getChildren().add(empty);
        } else {
            for (Quiz quiz : visible) {
                Label quizTitle = new Label(quiz.getTitle());
                quizTitle.setWrapText(true);
                quizTitle.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
                int total = quiz.getQuestionCount();
                VBox card = new VBox(8, quizTitle,
                        new Label(total + (total == 1 ? " question" : " questions")));
                Button take = new Button("Take quiz");
                take.setOnAction(e -> showAttempt(quiz));
                card.getChildren().add(new Label(quiz.isOwnedBy(activeUser)
                        ? "Created by you" : "Teacher quiz: " + quiz.getCreator().getName()));
                if (quiz.canBeTakenBy(activeUser)) card.getChildren().add(take);
                if (quiz.isOwnedBy(activeUser)) {
                    Button delete = new Button("Delete Quiz");
                    delete.setOnAction(e -> deleteQuiz(quiz));
                    card.getChildren().add(delete);
                } else if (student) {
                    boolean isKept = kept.contains(quiz);
                    Button keep = new Button(isKept ? "Remove from My Quizzes" : "Save to My Quizzes");
                    keep.setOnAction(e -> changeStudentSave(quiz, !isKept, noticeText -> showQuizList(noticeText, browsing)));
                    card.getChildren().add(keep);
                }
                if (quiz.isOwnedBy(activeUser) && "teacher".equalsIgnoreCase(activeUser.getRole())) {
                    CheckBox allowReview = new CheckBox("Allow students to review answers");
                    allowReview.setSelected(quiz.isReviewEnabled());
                    allowReview.setOnAction(e -> saveReviewSetting(quiz, allowReview));
                    card.getChildren().add(allowReview);
                }
                card.setPadding(new Insets(20));
                card.setStyle("-fx-background-color: white; -fx-background-radius: 12; -fx-border-color: #d8e4df; -fx-border-radius: 12;");
                list.getChildren().add(card);
            }
        }
        ScrollPane scroll = new ScrollPane(list);
        scroll.setFitToWidth(true);
        Label storageNote = new Label(quizStorageLabel());
        VBox footer = new VBox(storageNote);
        footer.setPadding(new Insets(24));
        root.setCenter(scroll);
        root.setBottom(footer);
        window.setTitle("Quiz Maker - " + page);
    }

    private boolean isCourseQuiz(Quiz quiz) {
        return courses.stream().anyMatch(course -> course.getQuizzes().contains(quiz));
    }

    private boolean canAccessQuiz(Quiz quiz) {
        if (!quiz.isVisibleTo(activeUser)) return false;
        if (quiz.isOwnedBy(activeUser) || !isCourseQuiz(quiz)) return true;
        LocalDate today = LocalDate.now();
        return courses.stream().anyMatch(course -> course.hasStudent(activeUser)
                && course.isOpen(quiz, today));
    }

    private void openQuizEditor(Course course) {
        reset();
        draftCourse = course;
        status.setText(course == null ? "" : "This quiz will be added to " + course.getCourseName() + ".");
        creationView.setVvalue(0);
        root.setCenter(creationView);
        root.setBottom(creationFooter);
        window.setTitle(course == null ? "Quiz Maker - Create quiz" : "Create quiz - " + course.getCourseName());
    }

    private void showCourses(String confirmation) {
        takingQuiz = false;
        VBox content = new VBox(14, new Label("Courses"));
        if (!confirmation.isBlank()) content.getChildren().add(new Label(confirmation));
        TextField code = new TextField();
        code.setPromptText("Course code");
        code.setAccessibleText("Course code");
        Label feedback = new Label();
        feedback.setWrapText(true);
        feedback.setStyle("-fx-text-fill: #a52a2a;");
        boolean teacher = "teacher".equals(activeUser.getRole());
        if (teacher) {
            TextField name = new TextField();
            name.setPromptText("Course name");
            name.setAccessibleText("Course name");
            Button create = new Button("Create course");
            create.setOnAction(e -> {
                String courseName = name.getText().strip();
                String courseCode = courseCode(code.getText());
                if (courseName.isBlank() || courseName.length() > 100) {
                    feedback.setText("Enter a course name with 1 to 100 characters.");
                } else if (!courseCode.matches("[A-Z0-9-]{4,16}")) {
                    feedback.setText("Use 4 to 16 letters, digits, or hyphens for the course code.");
                } else if (findCourse(courseCode) != null) {
                    feedback.setText("That course code is already in use.");
                } else {
                    Course course = new Course(courseName, courseCode, activeUser.getUserId(), List.of(), Set.of());
                    List<Course> updated = new ArrayList<>(courses);
                    updated.add(course);
                    try {
                        persistLibrary(savedQuizzes, keptQuizzes, allResults(), updated);
                        courses.add(course);
                        showCourse(course, "Course created.");
                    } catch (IOException ex) {
                        feedback.setText("Unable to create course. " + storageErrorDetail(ex));
                    }
                }
            });
            content.getChildren().add(new HBox(10, name, code, create));
        } else {
            Button join = new Button("Join course");
            join.setOnAction(e -> {
                Course course = findCourse(courseCode(code.getText()));
                if (course == null) {
                    feedback.setText("No course matches that code.");
                    return;
                }
                if (course.hasStudent(activeUser)) {
                    showCourse(course, "You already joined this course.");
                    return;
                }
                Set<String> students = new HashSet<>(course.getStudentIds());
                students.add(activeUser.getUserId());
                Course updated = course.withStudents(students);
                saveCourseChange(course, updated, "Course joined.");
            });
            content.getChildren().add(new HBox(10, code, join));
        }
        content.getChildren().add(feedback);
        for (Course course : courses) {
            if (!course.isOwnedBy(activeUser) && !course.hasStudent(activeUser)) continue;
            Button open = new Button(course.getCourseName());
            open.setOnAction(e -> showCourse(course, ""));
            content.getChildren().add(open);
        }
        showCoursePage(content, "Courses");
    }

    private String courseCode(String input) {
        return input.strip().toUpperCase(Locale.ROOT);
    }

    private Course findCourse(String code) {
        return courses.stream().filter(course -> course.getCode().equals(code)).findFirst().orElse(null);
    }

    private void showCourse(Course course, String confirmation) {
        takingQuiz = false;
        boolean owner = course.isOwnedBy(activeUser);
        if (!owner && !course.hasStudent(activeUser)) {
            showCourses("Join the course to view its quizzes.");
            return;
        }
        Button back = new Button("Back to courses");
        back.setOnAction(e -> showCourses(""));
        Label heading = new Label(course.getCourseName());
        heading.setStyle("-fx-font-size: 28px; -fx-font-weight: bold;");
        VBox content = new VBox(14, back, heading);
        if (!confirmation.isBlank()) content.getChildren().add(new Label(confirmation));
        List<Quiz> assigned = course.getQuizzes();
        if (owner) {
            content.getChildren().add(new Label("Course code: " + course.getCode()));
            Button create = new Button("Create quiz in course");
            create.setOnAction(e -> openQuizEditor(course));
            ChoiceBox<Quiz> available = new ChoiceBox<>();
            available.setAccessibleText("Existing quiz");
            available.setConverter(new javafx.util.StringConverter<Quiz>() {
                @Override public String toString(Quiz quiz) { return quiz == null ? "" : quiz.getTitle(); }
                @Override public Quiz fromString(String text) { return null; }
            });
            available.getItems().setAll(savedQuizzes.stream()
                    .filter(quiz -> quiz.isOwnedBy(activeUser) && !assigned.contains(quiz)).toList());
            Button add = new Button("Add existing quiz");
            add.disableProperty().bind(available.valueProperty().isNull());
            add.setOnAction(e -> saveCourseChange(course, withQuiz(course, available.getValue()), "Quiz added."));
            Button delete = new Button("Delete course");
            delete.setOnAction(e -> deleteCourse(course));
            content.getChildren().addAll(create, new HBox(10, available, add), delete);
        } else {
            Button leave = new Button("Leave course");
            leave.setOnAction(e -> leaveCourse(course));
            content.getChildren().add(leave);
        }

        if (assigned.isEmpty()) content.getChildren().add(new Label("No quizzes in this course yet."));
        Set<Quiz> kept = keptQuizzes.getOrDefault(activeUser.getUserId(), Set.of());
        for (Quiz quiz : assigned) {
            Label titleLabel = new Label(quiz.getTitle());
            titleLabel.setWrapText(true);
            HBox card = new HBox(12, titleLabel);
            LocalDate due = course.getDueDate(quiz);
            card.getChildren().add(new Label(due == null ? "No due date" : "Due " + due));
            if (owner) {
                DatePicker date = new DatePicker(due);
                date.setEditable(false);
                date.setAccessibleText("Due date for " + quiz.getTitle());
                Button saveDate = new Button("Set due date");
                saveDate.disableProperty().bind(date.valueProperty().isNull());
                saveDate.setOnAction(e -> saveCourseChange(course, course.withDueDate(quiz, date.getValue()),
                        "Due date saved. The quiz closes after that date."));
                Button clear = new Button("Clear due date");
                clear.setDisable(due == null);
                clear.setOnAction(e -> saveCourseChange(course, course.withDueDate(quiz, null),
                        "Due date cleared."));
                card.getChildren().addAll(date, saveDate, clear);
            } else if (course.isOpen(quiz, LocalDate.now())) {
                Button take = new Button("Take quiz");
                take.setOnAction(e -> showAttempt(quiz));
                boolean isKept = kept.contains(quiz);
                Button keep = new Button(isKept ? "Remove from My Quizzes" : "Save to My Quizzes");
                keep.setOnAction(e -> changeStudentSave(quiz, !isKept, message -> showCourse(course, message)));
                card.getChildren().addAll(take, keep);
            } else {
                card.getChildren().add(new Label("Closed"));
            }
            content.getChildren().add(card);
        }
        showCoursePage(content, course.getCourseName());
    }

    private void showCoursePage(VBox content, String title) {
        content.setPadding(new Insets(28));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
        root.setBottom(null);
        window.setTitle("Quiz Maker - " + title);
    }

    private Course withQuiz(Course course, Quiz quiz) {
        List<Quiz> assigned = course.getQuizzes();
        assigned.add(quiz);
        return course.withQuizzes(assigned);
    }

    private List<Course> replaceCourse(Course previous, Course updated) {
        List<Course> next = new ArrayList<>(courses);
        next.set(next.indexOf(previous), updated);
        return next;
    }

    private void saveCourseChange(Course previous, Course updated, String confirmation) {
        try {
            persistLibrary(savedQuizzes, keptQuizzes, allResults(), replaceCourse(previous, updated));
            courses.set(courses.indexOf(previous), updated);
            showCourse(updated, confirmation);
        } catch (IOException ex) {
            showStorageError("Unable to update course", storageErrorDetail(ex));
        }
    }

    private void showAttempt(Quiz quiz) {
        if (!quiz.canBeTakenBy(activeUser) || !canAccessQuiz(quiz)) {
            showQuizzes("This profile cannot take that quiz.");
            return;
        }
        takingQuiz = true;
        Label heading = new Label(quiz.getTitle());
        heading.setWrapText(true);
        heading.setStyle("-fx-font-size: 28px; -fx-font-weight: bold;");
        VBox content = new VBox(18, heading, new Label("Select one answer for every question, then submit."));
        content.setPadding(new Insets(28));
        List<ToggleGroup> answers = new ArrayList<>();
        List<Question> quizQuestions = quiz.getQuestions();
        for (int i = 0; i < quizQuestions.size(); i++) {
            Question question = quizQuestions.get(i);
            Label prompt = new Label((i + 1) + ". " + question.getQuestionText());
            prompt.setWrapText(true);
            VBox card = new VBox(12, prompt);
            card.setPadding(new Insets(20));
            card.setStyle("-fx-background-color: white; -fx-background-radius: 12;");
            ToggleGroup group = new ToggleGroup();
            answers.add(group);
            String[] choices = question.getChoices();
            for (int j = 0; j < choices.length; j++) {
                RadioButton choice = new RadioButton(choices[j]);
                choice.setWrapText(true);
                choice.setAccessibleText("Question " + (i + 1) + ", choice " + (j + 1) + ": " + choices[j]);
                choice.setToggleGroup(group);
                choice.setUserData(j + 1);
                card.getChildren().add(choice);
            }
            content.getChildren().add(card);
        }
        Label error = new Label();
        error.setWrapText(true);
        error.setStyle("-fx-text-fill: #a52a2a;");
        Button submit = new Button("Submit quiz");
        submit.setStyle("-fx-background-color: #176b5c; -fx-text-fill: white;");
        submit.setOnAction(e -> {
            if (!canAccessQuiz(quiz)) {
                error.setText("This quiz is closed or you no longer have access.");
                return;
            }
            List<Integer> submitted = new ArrayList<>();
            for (int i = 0; i < answers.size(); i++) {
                Toggle selected = answers.get(i).getSelectedToggle();
                if (selected == null) {
                    error.setText("Answer question " + (i + 1) + " before submitting.");
                    return;
                }
                submitted.add((Integer) selected.getUserData());
            }
            try {
                QuizResult result = new QuizGrader().grade(quiz, activeUser, submitted);
                pendingResult = result;
                takingQuiz = false;
                showResult(result);
            } catch (IllegalArgumentException ex) {
                error.setText(ex.getMessage());
            }
        });
        Button cancel = new Button("Cancel attempt");
        cancel.setOnAction(e -> {
            if (confirmDiscard()) showQuizzes("Attempt cancelled. No score was recorded.");
        });
        VBox footer = new VBox(12, new HBox(12, submit, cancel), error);
        footer.setPadding(new Insets(24));
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
        root.setBottom(footer);
        window.setTitle("Quiz Maker - Take quiz");
    }

    private void savePendingAttempt(QuizResult result) throws IOException {
        if (result == null || result != pendingResult || activeUser == null
                || !result.getStudent().getUserId().equals(activeUser.getUserId()))
            throw new IllegalArgumentException("This attempt cannot be saved by this user.");
        List<QuizResult> updated = allResults();
        updated.removeIf(previous -> previous.getQuiz() == result.getQuiz()
                && previous.getStudent().getUserId().equals(activeUser.getUserId()));
        updated.add(result);
        // Only replace the in-memory result after the disk save succeeds.
        persistLibrary(savedQuizzes, keptQuizzes, updated);
        resultFolder().saveResult(result);
        pendingResult = null;
    }

    private Folder resultFolder() {
        return resultFolder(activeUser);
    }

    private Folder resultFolder(User user) {
        resultOwners.putIfAbsent(user.getUserId(), user);
        return resultFolders.computeIfAbsent(user.getUserId(), id -> new Folder("My Results", user));
    }

    private List<QuizResult> allResults() {
        List<QuizResult> results = new ArrayList<>();
        for (User profile : resultOwners.values()) {
            results.addAll(resultFolders.get(profile.getUserId()).getResults(profile));
        }
        return results;
    }

    private void showMyResults() {
        takingQuiz = false;
        Label heading = new Label(activeUser.getName() + " - My Results");
        heading.setStyle("-fx-font-size: 32px; -fx-font-weight: bold;");
        VBox content = new VBox(18, heading);
        content.setPadding(new Insets(28));
        List<QuizResult> results = resultFolder().getResults(activeUser);
        if (!"student".equals(activeUser.getRole())) {
            content.getChildren().add(new Label("Saved attempts are available to student profiles."));
        } else if (results.isEmpty()) {
            content.getChildren().add(new Label("No saved results yet. Complete a quiz and click Save attempt."));
        }
        for (QuizResult result : results) {
            Label quizTitle = new Label(result.getQuiz().getTitle());
            quizTitle.setWrapText(true);
            quizTitle.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
            Label score = new Label(result.getScore() + " / " + result.getTotalQuestions()
                    + " correct - " + String.format(java.util.Locale.US, "%.1f%%", result.getPercentage()));
            Button open = new Button("View result");
            open.setOnAction(e -> showResult(result));
            VBox card = new VBox(10, quizTitle, score, open);
            card.setPadding(new Insets(20));
            card.setStyle("-fx-background-color: white; -fx-background-radius: 12;");
            content.getChildren().add(card);
        }
        Label note = new Label("Your latest saved attempt for each quiz is stored locally.");
        note.setWrapText(true);
        content.getChildren().add(note);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
        root.setBottom(null);
        window.setTitle("Quiz Maker - My Results");
    }

    private void showResult(QuizResult result) {
        if (activeUser == null || !result.getStudent().getUserId().equals(activeUser.getUserId())
                || (result != pendingResult && !resultFolder().getResults(activeUser).contains(result))) {
            showMyResults();
            return;
        }
        Label heading = new Label("Quiz results");
        heading.setStyle("-fx-font-size: 32px; -fx-font-weight: bold;");
        Label quizTitle = new Label(result.getQuiz().getTitle());
        quizTitle.setWrapText(true);
        Label score = new Label(result.getScore() + " / " + result.getTotalQuestions() + " correct");
        score.setStyle("-fx-font-size: 26px; -fx-text-fill: #176b5c;");
        Label percentage = new Label(String.format(java.util.Locale.US, "%.1f%%", result.getPercentage()));
        Button back = new Button("Back to My quizzes");
        back.setOnAction(e -> { if (confirmDiscard()) showQuizzes(""); });
        Button retry = new Button("Try again");
        retry.setOnAction(e -> { if (confirmDiscard()) showAttempt(result.getQuiz()); });
        retry.setDisable(!savedQuizzes.contains(result.getQuiz()) || !canAccessQuiz(result.getQuiz()));
        Button results = new Button("My Results");
        results.setOnAction(e -> { if (confirmDiscard()) showMyResults(); });
        Label note = new Label(result == pendingResult
                ? "Not saved yet. Save attempt keeps this result and replaces your previous saved attempt for this quiz."
                : "Saved to My Results.");
        note.setWrapText(true);
        Button saveAttempt = new Button("Save attempt");
        saveAttempt.setDisable(result != pendingResult);
        saveAttempt.setOnAction(e -> {
            try {
                savePendingAttempt(result);
                note.setText("Saved to My Results. Your latest saved attempt is kept for this quiz.");
                note.setStyle("-fx-text-fill: #176b5c;");
                saveAttempt.setDisable(true);
            } catch (IOException | IllegalArgumentException ex) {
                note.setText("Unable to save attempt. " + ex.getMessage() + " You can retry saving.");
                note.setStyle("-fx-text-fill: #a52a2a;");
            }
        });
        HBox actions = new HBox(12, saveAttempt, back, retry, results);
        VBox content = new VBox(20, heading, quizTitle, score, percentage, note, actions);
        ScrollPane scroll = new ScrollPane(content);
        boolean quizAvailableForReview = !savedQuizzes.contains(result.getQuiz()) || canAccessQuiz(result.getQuiz());
        if (result.canReview(activeUser) && quizAvailableForReview) {
            Label reviewHeading = new Label("Answer review");
            reviewHeading.setStyle("-fx-font-size: 24px; -fx-font-weight: bold;");
            content.getChildren().add(reviewHeading);
            Button review = new Button("Review");
            review.setOnAction(e -> {
                double scrollableHeight = content.getHeight() - scroll.getViewportBounds().getHeight();
                if (scrollableHeight > 0) {
                    scroll.setVvalue(Math.min(1, reviewHeading.getLayoutY() / scrollableHeight));
                }
                reviewHeading.setFocusTraversable(true);
                reviewHeading.requestFocus();
            });
            actions.getChildren().add(review);
            int number = 1;
            for (QuizResult.AnswerReview answer : result.getAnswerReview(activeUser)) {
                Label prompt = new Label(number++ + ". " + answer.questionText());
                prompt.setWrapText(true);
                Label outcome = new Label(answer.isCorrect() ? "Correct" : "Incorrect");
                outcome.setStyle("-fx-font-weight: bold; -fx-text-fill: "
                        + (answer.isCorrect() ? "#176b5c;" : "#a52a2a;"));
                VBox card = new VBox(10, prompt, outcome);
                for (int i = 0; i < answer.choices().size(); i++) {
                    int choice = i + 1;
                    String marker = choice == answer.submittedAnswer() ? " (your answer)" : "";
                    if (choice == answer.correctAnswer()) marker += " (correct answer)";
                    Label option = new Label(choice + ". " + answer.choices().get(i) + marker);
                    option.setWrapText(true);
                    card.getChildren().add(option);
                }
                card.setPadding(new Insets(20));
                card.setStyle("-fx-background-color: white; -fx-background-radius: 12;");
                content.getChildren().add(card);
            }
        } else {
            Label restricted = new Label(quizAvailableForReview
                    ? "Answer review is not enabled for this quiz. Your score remains available."
                    : "This quiz is closed or you no longer have access. Your score remains available.");
            restricted.setWrapText(true);
            content.getChildren().add(restricted);
        }
        content.setPadding(new Insets(28));
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
        root.setBottom(null);
        window.setTitle("Quiz Maker - Results");
    }

    private void addQuestion() {
        QuestionForm form = new QuestionForm(forms.size() + 1);
        forms.add(form);
        questionList.getChildren().add(form.card);
        dirty = true;
    }

    private void saveQuiz() {
        try {
            if (title.getText().isBlank()) throw new IllegalArgumentException("Enter a quiz title.");
            String quizTitle = title.getText().trim();
            boolean duplicateTitle = savedQuizzes.stream()
                    .filter(savedQuiz -> savedQuiz.isOwnedBy(activeUser))
                    .anyMatch(savedQuiz -> savedQuiz.getTitle().trim().equalsIgnoreCase(quizTitle));

            if (duplicateTitle) {
                throw new IllegalArgumentException(
                        "You already have a quiz with this title. Choose a different title.");
            }

            Quiz quiz = new Quiz(quizTitle, activeUser);
            for (QuestionForm form : forms) quiz.addQuestion(form.toQuestion());
            List<Quiz> updatedQuizzes = new ArrayList<>(savedQuizzes);
            updatedQuizzes.add(quiz);
            Course target = draftCourse;
            Course updatedCourse = target == null ? null : withQuiz(target, quiz);
            List<Course> updatedCourses = target == null ? courses : replaceCourse(target, updatedCourse);
            persistLibrary(updatedQuizzes, keptQuizzes, allResults(), updatedCourses);
            savedQuizzes.add(quiz);
            if (target != null) courses.set(courses.indexOf(target), updatedCourse);
            reset();
            String confirmation = "Saved: " + quiz.getTitle() + " (" + quiz.getQuestionCount() + " questions).";
            if (updatedCourse == null) showQuizzes(confirmation);
            else showCourse(updatedCourse, confirmation);
        } catch (IllegalArgumentException ex) {
            message(ex.getMessage(), true);
        } catch (IOException ex) {
            message("Unable to save quiz. " + storageErrorDetail(ex), true);
        }
    }

    private void saveReviewSetting(Quiz quiz, CheckBox allowReview) {
        boolean previous = quiz.isReviewEnabled();
        try {
            quiz.setReviewEnabled(activeUser, allowReview.isSelected());
            persistQuizzes(savedQuizzes);
        } catch (IOException ex) {
            quiz.setReviewEnabled(activeUser, previous);
            allowReview.setSelected(previous);
            showStorageError("Unable to save review settings", storageErrorDetail(ex));
        } catch (IllegalArgumentException ex) {
            allowReview.setSelected(previous);
            showStorageError("Unable to save review settings", ex.getMessage());
        }
    }

    private void changeStudentSave(Quiz quiz, boolean keep, java.util.function.Consumer<String> onSuccess) {
        if (!"student".equalsIgnoreCase(activeUser.getRole()) || quiz.isOwnedBy(activeUser)
                || !canAccessQuiz(quiz) || !savedQuizzes.contains(quiz)) {
            return;
        }

        String studentId = activeUser.getUserId();
        Map<String, Set<Quiz>> updated = new HashMap<>(keptQuizzes);
        Set<Quiz> studentList = new HashSet<>(updated.getOrDefault(studentId, Set.of()));
        if (keep) studentList.add(quiz);
        else studentList.remove(quiz);
        if (studentList.isEmpty()) updated.remove(studentId);
        else updated.put(studentId, studentList);

        try {
            persistLibrary(savedQuizzes, updated);
            keptQuizzes.clear();
            keptQuizzes.putAll(updated);
            onSuccess.accept(keep ? "Saved to My Quizzes." : "Removed from My Quizzes.");
        } catch (IOException ex) {
            showStorageError("Unable to update My Quizzes", storageErrorDetail(ex));
        }
    }

    private void leaveCourse(Course course) {
        if (!course.hasStudent(activeUser) || !courses.contains(course)) return;
        if (!confirmAction("Leave course?", "You can rejoin with the course code. Your past scores will remain.")) return;

        String studentId = activeUser.getUserId();
        Set<String> students = new HashSet<>(course.getStudentIds());
        students.remove(studentId);
        List<Course> updatedCourses = replaceCourse(course, course.withStudents(students));
        Map<String, Set<Quiz>> updatedLists = new HashMap<>(keptQuizzes);
        Set<Quiz> kept = new HashSet<>(updatedLists.getOrDefault(studentId, Set.of()));
        kept.removeIf(quiz -> course.getQuizzes().contains(quiz)
                && updatedCourses.stream().noneMatch(other -> other.hasStudent(activeUser)
                && other.getQuizzes().contains(quiz)));
        if (kept.isEmpty()) updatedLists.remove(studentId);
        else updatedLists.put(studentId, kept);
        try {
            persistLibrary(savedQuizzes, updatedLists, allResults(), updatedCourses);
            courses.clear();
            courses.addAll(updatedCourses);
            keptQuizzes.clear();
            keptQuizzes.putAll(updatedLists);
            showCourses("Course left.");
        } catch (IOException ex) {
            showStorageError("Unable to leave course", storageErrorDetail(ex));
        }
    }

    private void deleteCourse(Course course) {
        if (!course.isOwnedBy(activeUser) || !courses.contains(course)) return;
        if (!confirmAction("Delete course?", "Delete " + course.getCourseName()
                + " and all " + course.getQuizzes().size() + " quizzes in it?"
                + " These quizzes will also be removed from any other courses and saved lists.")) return;

        try {
            removeQuizzes(Set.copyOf(course.getQuizzes()), course);
            showCourses("Course and its quizzes deleted.");
        } catch (IOException ex) {
            showStorageError("Unable to delete course", storageErrorDetail(ex));
        }
    }

    private void deleteQuiz(Quiz quiz) {
        if (!quiz.isOwnedBy(activeUser) || !savedQuizzes.contains(quiz)) return;
        if (!confirmAction("Delete quiz?", "Delete " + quiz.getTitle() + " from the app and all saved lists?")) return;
        try {
            removeQuizzes(Set.of(quiz), null);
            showQuizzes("Quiz deleted.");
        } catch (IOException ex) {
            showStorageError("Unable to delete quiz", storageErrorDetail(ex));
        }
    }

    private boolean confirmAction(String heading, String detail) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, detail, ButtonType.CANCEL, ButtonType.OK);
        confirm.initOwner(window);
        confirm.setHeaderText(heading);
        return confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void removeQuizzes(Set<Quiz> removed, Course deletedCourse) throws IOException {
        List<Quiz> updatedQuizzes = new ArrayList<>(savedQuizzes);
        updatedQuizzes.removeAll(removed);
        Map<String, Set<Quiz>> updatedLists = new HashMap<>();
        keptQuizzes.forEach((studentId, quizzes) -> {
            Set<Quiz> kept = new HashSet<>(quizzes);
            kept.removeAll(removed);
            if (!kept.isEmpty()) updatedLists.put(studentId, kept);
        });
        List<Course> updatedCourses = courses.stream().filter(course -> course != deletedCourse).map(course -> {
            List<Quiz> assigned = course.getQuizzes();
            return assigned.removeAll(removed) ? course.withQuizzes(assigned) : course;
        }).toList();

        List<Quiz> reviewWasEnabled = removed.stream()
                .filter(quiz -> isCourseQuiz(quiz) && quiz.isReviewEnabled()).toList();
        for (Quiz quiz : reviewWasEnabled) quiz.setReviewEnabled(activeUser, false);
        try {
            persistLibrary(updatedQuizzes, updatedLists, allResults(), updatedCourses);
        } catch (IOException ex) {
            for (Quiz quiz : reviewWasEnabled) quiz.setReviewEnabled(activeUser, true);
            throw ex;
        }
        courses.clear();
        courses.addAll(updatedCourses);
        savedQuizzes.removeAll(removed);
        keptQuizzes.clear();
        keptQuizzes.putAll(updatedLists);
    }


    private void persistQuizzes(List<Quiz> quizzes) throws IOException {
        persistLibrary(quizzes, keptQuizzes);
    }

    private void persistLibrary(List<Quiz> quizzes, Map<String, Set<Quiz>> kept) throws IOException {
        persistLibrary(quizzes, kept, allResults());
    }

    private void persistLibrary(List<Quiz> quizzes, Map<String, Set<Quiz>> kept,
                                List<QuizResult> results) throws IOException {
        persistLibrary(quizzes, kept, results, courses);
    }

    private void persistLibrary(List<Quiz> quizzes, Map<String, Set<Quiz>> kept,
                                List<QuizResult> results, List<Course> updatedCourses) throws IOException {
        if (!storageAvailable) {
            throw new IOException("Local storage is unavailable for this session.");
        }
        storage.saveLibrary(quizzes, kept, results, updatedCourses);
    }

    private String quizStorageLabel() {
        return storageAvailable ? "Quizzes are saved locally on this computer."
                : "Local saving is unavailable for this session.";
    }

    private String storageErrorDetail(IOException ex) {
        String detail = ex.getMessage();
        return detail == null || detail.isBlank() ? "The quiz storage file could not be read or written." : detail;
    }

    private void showStorageError(String header, String detail) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(window);
        alert.setHeaderText(header);
        alert.setContentText(detail);
        alert.showAndWait();
    }

    private void reset() {
        draftCourse = null;
        title.clear();
        forms.clear();
        questionList.getChildren().clear();
        addQuestion();
        dirty = false;
    }

    private void message(String text, boolean error) {
        status.setText(text);
        status.setStyle("-fx-text-fill: " + (error ? "#a52a2a" : "#176b5c") + ";");
    }

    private boolean confirmDiscard() {
        if (pendingResult != null) {
            if (!confirmAction("Unsaved result", "Leave without saving this attempt? Your previous saved result will remain."))
                return false;
            pendingResult = null;
        }
        if (!dirty && !takingQuiz) return true;
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION,
                takingQuiz ? "Leave this attempt? Your answers will be discarded."
                        : "Discard the unsaved quiz draft?", ButtonType.CANCEL, ButtonType.OK);
        alert.setHeaderText("Unsaved changes");
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private class QuestionForm {
        final int number;
        final VBox card = new VBox(12);
        final TextField text = new TextField();
        final VBox options = new VBox(10);
        final List<TextField> choices = new ArrayList<>();
        final ToggleGroup correct = new ToggleGroup();

        QuestionForm(int number) {
            this.number = number;
            Label label = new Label("Question " + number);
            label.setStyle("-fx-font-size: 20px; -fx-font-weight: bold;");
            text.setPromptText("Enter question");
            text.setAccessibleText("Question " + number);
            text.textProperty().addListener((o, a, b) -> dirty = true);
            correct.selectedToggleProperty().addListener((o, a, b) -> dirty = true);
            Button add = new Button("+ Add option");
            add.setOnAction(e -> addOption());
            card.setPadding(new Insets(22));
            card.setStyle("-fx-background-color: white; -fx-background-radius: 12; -fx-border-color: #d8e4df; -fx-border-radius: 12;");
            card.getChildren().addAll(label, text, new Label("Answer choices - select the correct answer"), options, add);
            addOption();
            addOption();
        }

        void addOption() {
            int index = choices.size() + 1;
            TextField field = new TextField();
            field.setPromptText("Choice " + index);
            field.setAccessibleText("Question " + number + " choice " + index);
            field.textProperty().addListener((o, a, b) -> dirty = true);
            RadioButton radio = new RadioButton("Correct");
            radio.setAccessibleText("Question " + number + " correct choice " + index);
            radio.setToggleGroup(correct);
            radio.setUserData(index);
            HBox row = new HBox(16, field, radio);
            HBox.setHgrow(field, Priority.ALWAYS);
            choices.add(field);
            options.getChildren().add(row);
            dirty = true;
        }

        Question toQuestion() {
            if (text.getText().isBlank()) throw new IllegalArgumentException("Enter text for question " + number + ".");
            String[] answers = choices.stream().map(f -> f.getText().trim()).toArray(String[]::new);
            for (String answer : answers) {
                if (answer.isEmpty()) throw new IllegalArgumentException("Fill every choice for question " + number + ".");
            }
            if (correct.getSelectedToggle() == null) {
                throw new IllegalArgumentException("Select the correct answer for question " + number + ".");
            }
            return new Question(text.getText().trim(), answers, (Integer) correct.getSelectedToggle().getUserData());
        }
    }
}
