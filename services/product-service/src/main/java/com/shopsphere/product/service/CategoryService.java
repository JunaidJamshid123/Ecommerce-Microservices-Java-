package com.shopsphere.product.service;

import com.shopsphere.product.dto.request.CategoryRequest;
import com.shopsphere.product.dto.response.CategoryResponse;
import com.shopsphere.product.entity.Category;
import com.shopsphere.product.exception.BadRequestException;
import com.shopsphere.product.exception.ConflictException;
import com.shopsphere.product.exception.ResourceNotFoundException;
import com.shopsphere.product.mapper.CategoryMapper;
import com.shopsphere.product.repository.CategoryRepository;
import com.shopsphere.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Business logic for categories: the visible tree, slugs, cycle checks and safe deletion. */
@Slf4j
@Service
@RequiredArgsConstructor
public class CategoryService {

    private static final Comparator<CategoryResponse> BY_NAME =
            Comparator.comparing(CategoryResponse::name, String.CASE_INSENSITIVE_ORDER);

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final CategoryMapper categoryMapper;

    public List<CategoryResponse> getActiveTree() {
        Map<String, List<Category>> childrenByParent = groupByParent(categoryRepository.findByActiveTrue());
        return buildTree(childrenByParent.getOrDefault(null, List.of()), childrenByParent);
    }

    public CategoryResponse getActiveCategory(String id) {
        List<Category> active = categoryRepository.findByActiveTrue();
        Map<String, Category> activeById = indexById(active);
        Category category = activeById.get(id);
        if (category == null || !ancestorsActive(category, activeById)) {
            throw ResourceNotFoundException.of("Category", id);
        }
        Map<String, List<Category>> childrenByParent = groupByParent(active);
        return categoryMapper.toResponse(category, buildTree(childrenByParent.getOrDefault(id, List.of()), childrenByParent));
    }

    public CategoryResponse getActiveCategoryBySlug(String slug) {
        Category category = categoryRepository.findBySlug(slug)
                .orElseThrow(() -> ResourceNotFoundException.of("Category", slug));
        return getActiveCategory(category.getId());
    }

    public Set<String> getVisibleSubtreeIds(String categoryId) {
        List<Category> active = categoryRepository.findByActiveTrue();
        Map<String, Category> activeById = indexById(active);
        Category root = activeById.get(categoryId);
        if (root == null || !ancestorsActive(root, activeById)) {
            return Set.of();
        }
        return collectSubtreeIds(categoryId, groupByParent(active));
    }

    public List<CategoryResponse> getAllCategories() {
        return categoryRepository.findAll(Sort.by("name")).stream()
                .map(categoryMapper::toResponse)
                .toList();
    }

    public CategoryResponse getCategory(String id) {
        return categoryMapper.toResponse(findCategory(id));
    }

    public Set<String> getSubtreeIds(String categoryId) {
        List<Category> all = categoryRepository.findAll();
        if (all.stream().noneMatch(c -> c.getId().equals(categoryId))) {
            return Set.of();
        }
        return collectSubtreeIds(categoryId, groupByParent(all));
    }

    public CategoryResponse createCategory(CategoryRequest request) {
        Category category = new Category();
        categoryMapper.updateEntity(category, request);
        category.setParentId(validateParent(null, request.parentId()));
        category.setSlug(SlugGenerator.uniqueSlug(category.getName(), categoryRepository::existsBySlug));

        Category saved = categoryRepository.save(category);
        log.info("Created category {} ({})", saved.getId(), saved.getSlug());
        return categoryMapper.toResponse(saved);
    }

    public CategoryResponse updateCategory(String id, CategoryRequest request) {
        Category category = findCategory(id);
        categoryMapper.updateEntity(category, request);
        category.setParentId(validateParent(id, request.parentId()));
        return categoryMapper.toResponse(categoryRepository.save(category));
    }

    public void deleteCategory(String id) {
        Category category = findCategory(id);
        if (categoryRepository.existsByParentId(id)) {
            throw new ConflictException("Category has subcategories. Move or delete them first.");
        }
        if (productRepository.existsByCategoryId(id)) {
            throw new ConflictException("Category still contains products. Move or delete them first.");
        }
        categoryRepository.delete(category);
        log.info("Deleted category {} ({})", id, category.getSlug());
    }

    public Map<String, Category> findByIds(Collection<String> ids) {
        return indexById(categoryRepository.findAllById(ids));
    }

    public boolean exists(String id) {
        return categoryRepository.existsById(id);
    }

    private Category findCategory(String id) {
        return categoryRepository.findById(id).orElseThrow(() -> ResourceNotFoundException.of("Category", id));
    }

    private String validateParent(String categoryId, String parentId) {
        if (parentId == null || parentId.isBlank()) {
            return null;
        }
        String normalized = parentId.trim();
        if (normalized.equals(categoryId)) {
            throw new BadRequestException("A category cannot be its own parent.");
        }
        Map<String, Category> all = indexById(categoryRepository.findAll());
        Category parent = all.get(normalized);
        if (parent == null) {
            throw new BadRequestException("Parent category not found: " + normalized);
        }
        if (categoryId != null) {
            int depth = 0;
            for (Category current = parent; current != null && depth++ < 100;
                 current = current.getParentId() == null ? null : all.get(current.getParentId())) {
                if (categoryId.equals(current.getId())) {
                    throw new BadRequestException("A category cannot be moved under one of its own subcategories.");
                }
            }
        }
        return normalized;
    }

    private List<CategoryResponse> buildTree(List<Category> nodes, Map<String, List<Category>> childrenByParent) {
        return nodes.stream()
                .map(node -> categoryMapper.toResponse(node,
                        buildTree(childrenByParent.getOrDefault(node.getId(), List.of()), childrenByParent)))
                .sorted(BY_NAME)
                .toList();
    }

    private static boolean ancestorsActive(Category category, Map<String, Category> activeById) {
        String parentId = category.getParentId();
        int depth = 0;
        while (parentId != null) {
            Category parent = activeById.get(parentId);
            if (parent == null || ++depth > 100) {
                return false;
            }
            parentId = parent.getParentId();
        }
        return true;
    }

    private static Set<String> collectSubtreeIds(String rootId, Map<String, List<Category>> childrenByParent) {
        Set<String> ids = new LinkedHashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        queue.add(rootId);
        while (!queue.isEmpty()) {
            String id = queue.poll();
            if (ids.add(id)) {
                childrenByParent.getOrDefault(id, List.of()).forEach(child -> queue.add(child.getId()));
            }
        }
        return ids;
    }

    private static Map<String, List<Category>> groupByParent(Collection<Category> categories) {
        Map<String, List<Category>> map = new HashMap<>();
        categories.forEach(c -> map.computeIfAbsent(c.getParentId(), k -> new ArrayList<>()).add(c));
        return map;
    }

    private static Map<String, Category> indexById(Collection<Category> categories) {
        return categories.stream().collect(Collectors.toMap(Category::getId, Function.identity()));
    }
}
