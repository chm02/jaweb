import json
import os
import urllib.request

from selenium.webdriver.common.by import By
from selenium.webdriver.support import expected_conditions as expected
from selenium.webdriver.support.ui import WebDriverWait


BASE_URL = os.getenv("E2E_BASE_URL", "http://127.0.0.1:5173").rstrip("/")
ADMIN_PASSWORD = os.getenv("E2E_ADMIN_PASSWORD", "admin123")


def test_home_and_quiz_courses_navigation(driver):
    driver.get(BASE_URL)
    wait = WebDriverWait(driver, 15)
    wait.until(expected.visibility_of_element_located((By.CSS_SELECTOR, "nav[aria-label='Navigation principale']")))
    assert "Jaweb" in driver.title

    nav = driver.find_element(By.CSS_SELECTOR, "nav[aria-label='Navigation principale']")
    nav.find_element(By.XPATH, ".//button[normalize-space()='Cours']").click()
    wait.until(expected.visibility_of_element_located((By.XPATH, "//*[contains(text(), 'Les cours qui font avancer')]")))
    nav = driver.find_element(By.CSS_SELECTOR, "nav[aria-label='Navigation principale']")
    nav.find_element(By.XPATH, ".//button[normalize-space()='Quiz']").click()
    wait.until(expected.visibility_of_element_located((By.XPATH, "//*[contains(text(), 'Quel est ton terrain de jeu')]")))


def test_admin_login_opens_quiz_crud(driver):
    driver.get(BASE_URL)
    wait = WebDriverWait(driver, 15)
    password = wait.until(expected.visibility_of_element_located((By.ID, "admin-password")))
    password.send_keys(ADMIN_PASSWORD)
    driver.find_element(By.CSS_SELECTOR, "form.jw-admin-login button[type='submit']").click()

    wait.until(expected.visibility_of_element_located((By.XPATH, "//*[normalize-space()='Gestion des quiz']")))
    assert driver.find_element(By.XPATH, "//button[contains(., 'Créer un quiz')]").is_displayed()


def _json_request(url, method="GET"):
    request = urllib.request.Request(url, method=method)
    with urllib.request.urlopen(request, timeout=10) as response:
        return json.loads(response.read().decode("utf-8"))


def test_player_link_loads_join_screen_without_blocking_error(driver):
    quizzes = _json_request(f"{BASE_URL}/api/quizzes")
    assert quizzes, "Le catalogue public ne contient aucun quiz."
    pin = quizzes[0].get("pinCode")
    assert pin, "Le premier quiz ne contient pas de PIN."
    _json_request(f"{BASE_URL}/api/sessions/{pin}/open", method="POST")

    driver.get(f"{BASE_URL}/play?pin={pin}")
    wait = WebDriverWait(driver, 15)
    join_field = wait.until(expected.visibility_of_element_located((By.ID, "player-name")))
    assert join_field.is_displayed()
    assert not driver.find_elements(By.CSS_SELECTOR, "[role='alert']")
