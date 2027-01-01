/*
 * Copyright 2026 European Union
 *
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by the European
 * Commission – subsequent versions of the EUPL (the "Licence"); You may not use this work except in
 * compliance with the Licence. You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the Licence
 * is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the Licence for the specific language governing permissions and limitations under
 * the Licence.
 */
package eu.europa.ted.efx.sdk2;

import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.field;
import static eu.europa.ted.efx.interfaces.SymbolResolver.DataElement.node;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import eu.europa.ted.eforms.sdk.entity.SdkNoticeSubtype;
import eu.europa.ted.efx.EfxTranslator;
import eu.europa.ted.efx.exceptions.SymbolResolutionException;
import eu.europa.ted.efx.exceptions.ThrowingErrorListener;
import eu.europa.ted.efx.exceptions.TranslatorConfigurationException;
import eu.europa.ted.efx.interfaces.ScriptGenerator;
import eu.europa.ted.efx.interfaces.SymbolResolver;
import eu.europa.ted.efx.interfaces.TranslatorOptions;
import eu.europa.ted.efx.model.PrivacySetting;
import eu.europa.ted.efx.model.expressions.Expression;
import eu.europa.ted.efx.model.expressions.PathExpression;
import eu.europa.ted.efx.model.expressions.scalar.NodePath;
import eu.europa.ted.efx.model.expressions.scalar.NumericPath;
import eu.europa.ted.efx.model.expressions.scalar.StringPath;
import eu.europa.ted.efx.model.references.FieldReference;
import eu.europa.ted.efx.model.references.EntityReference;
import eu.europa.ted.efx.model.references.Notation;
import eu.europa.ted.efx.references.BusinessEntityResolver;
import eu.europa.ted.efx.references.EfxReferenceResolver;

/** A third-party resolver supplies names and addresses from memory. It has no SDK repository. */
class MapBackedEntityResolutionTest {
  private static final String VERSION = "eforms-sdk-2.0";
  private static final String BOOK_ID = "BT-1-Book";
  private static final String AUTHOR_ID = "BT-2-Author";
  private static final String AUTHOR_REF = "BT-3-Book";
  private static final String RANK = "BT-1-Book-Rank";
  private static final String NAME = "BT-4-Author";
  private static final String BOOK = "ND-Book";
  private static final String AUTHOR = "WriterCollection";
  private static final String FEATURED = "ND-FeaturedAuthor";
  private static final String FEATURED_ID = "BT-5-FeaturedAuthor";
  private static final String MENTOR_ID = "BT-6-FeaturedAuthor";
  private static final String ROOT = "ND-Root";

  private record Type(String anchor, String key, List<String> properties) {}
  private record Field(String parentId, String type, String attributeOf, String attributeName) {
    Field(String parent, String type) { this(parent, type, null, null); }
  }

  private static final Map<String, Type> TYPES = Map.of(
      "Notice", new Type(ROOT, null, List.of("books", "authors", "featuredAuthors")),
      "Book", new Type(BOOK, BOOK_ID, List.of("id", "author")),
      "FeaturedAuthor", new Type(FEATURED, null, List.of("mentor", "_self_", "name")),
      "Author", new Type(AUTHOR, AUTHOR_ID, List.of("id", "name")));
  private static final Map<String, String> ENTITIES = Map.of("notice", "Notice", "notice.books", "Book",
      "notice.featuredAuthors", "FeaturedAuthor", "notice.featuredAuthors._self_", "Author",
      "notice.featuredAuthors.mentor", "Author",
      "notice.books.author", "Author", "notice.authors", "Author");
  private static final Map<String, String> MEMBERS = Map.of("notice.books.id", BOOK_ID,
      "notice.featuredAuthors.name", NAME, "notice.authors.id", AUTHOR_ID, "notice.authors.name", NAME,
      "notice.books.author", AUTHOR_REF, "notice.featuredAuthors._self_", FEATURED_ID,
      "notice.featuredAuthors.mentor", MENTOR_ID);
  private static final Map<String, String> LOOKUPS = Map.of(
      "notice.books.author", AUTHOR, "notice.featuredAuthors._self_", AUTHOR,
      "notice.featuredAuthors.mentor", AUTHOR);
  private static final Map<String, Field> FIELDS = Map.of(BOOK_ID, new Field(BOOK, "id"),
      RANK, new Field(BOOK, "integer", BOOK_ID, "rank"), AUTHOR_REF, new Field(BOOK, "id-ref"),
      FEATURED_ID, new Field(FEATURED, "id-ref"), MENTOR_ID, new Field(FEATURED, "id-ref"),
      AUTHOR_ID, new Field(AUTHOR, "id"), NAME, new Field(AUTHOR, "text"));

  @Test
  void bothNotationsSelectTheAddressSuppliedByTheApplication() throws Exception {
    var dependencies = new SdkCorpusDependencyFactory(new JsonSymbols());
    var entity = "WITH Book SELECT .id";
    var ids = "WITH ND-Book SELECT BT-1-Book";
    assertEquals("($['library'][*])/(@['book-number'])", EfxTranslator.translateExpression(dependencies, VERSION, entity));
    assertEquals("($['library'][*])/(@['book-number'])", EfxTranslator.translateExpression(dependencies, VERSION, ids));
    assertEquals(ids, EfxTranslator.rewriteExpression(dependencies, VERSION, entity, Notation.FIELD));
    assertEquals(entity, EfxTranslator.rewriteExpression(dependencies, VERSION, ids, Notation.ENTITY));
  }

  @Test
  void aStructuralReadDoesNotLoadOtherBranchesOrRequestTheirAddresses() throws Exception {
    var symbols = new JsonSymbols() {
      @Override
      public PropertyType getTypeOfEntityProperty(String path) {
        assertTrue(Set.of("notice", "notice.books", "notice.books.id").contains(path), path);
        return super.getTypeOfEntityProperty(path);
      }

      @Override
      public String getParentNodeOfField(String id) {
        assertEquals(BOOK_ID, id);
        return super.getParentNodeOfField(id);
      }

      @Override
      public PathExpression getAbsolutePathOfNode(String id) {
        assertEquals(BOOK, id);
        return super.getAbsolutePathOfNode(id);
      }
    };
    var app = new SdkCorpusDependencyFactory(symbols);
    assertEquals("($['library'][*])/(@['book-number'])", EfxTranslator.translateExpression(app, VERSION, "WITH notice.books SELECT .id"));
    assertEquals("($['library'][*])/(@['book-number'])", EfxTranslator.translateExpression(app, VERSION, "WITH Book SELECT .id"));
    assertEquals("WITH Book SELECT .id",
        EfxTranslator.rewriteExpression(app, VERSION, "WITH ND-Book SELECT BT-1-Book", Notation.ENTITY));
  }

  @Test
  void namingAnAuthorDoesNotRequireResolvingTheBooksThatReferToIt() {
    var symbols = new JsonSymbols() {
      @Override
      public String getAnchorNodeOfEntity(String entity) {
        assertNotEquals("Book", entity);
        return super.getAnchorNodeOfEntity(entity);
      }

      @Override
      public String getIdentifierFieldOfEntity(String entity) {
        throw new AssertionError("A direct node selection does not follow a reference to " + entity);
      }
    };
    var resolver = new BusinessEntityResolver(symbols);
    var author = new FieldReference(node(ROOT), node(AUTHOR));
    assertEquals(List.of(new EntityReference(List.of(), List.of("authors"))), resolver.toEntityReferences(author));
    var anchor = resolver.findAnchoredReference(author.target()).orElseThrow();
    assertEquals("Author", anchor.type());
    assertTrue(anchor.members().isEmpty());
  }

  @Test
  void aRewriteReusesMetadataOnlyWithinItsOwnResolver() throws Exception {
    var symbols = new JsonSymbols() {
      int bookTypes;
      int bookNames;

      @Override
      public PropertyType getTypeOfEntityProperty(String path) {
        if (path.equals("notice.books")) {
          this.bookTypes++;
        }
        return super.getTypeOfEntityProperty(path);
      }

      @Override
      public List<String> getEntityNotationsOfNode(String id) {
        if (id.equals(BOOK)) {
          this.bookNames++;
        }
        return super.getEntityNotationsOfNode(id);
      }
    };
    var app = new SdkCorpusDependencyFactory(symbols);
    for (int pass = 1; pass <= 2; pass++) {
      assertEquals("WITH Book SELECT .id",
          EfxTranslator.rewriteExpression(app, VERSION, "WITH ND-Book SELECT BT-1-Book", Notation.ENTITY));
      assertEquals(pass, symbols.bookTypes);
      assertEquals(pass, symbols.bookNames);
    }
  }

  @Test
  void aQualifiedMemberNeverBecomesAnSdkPropertyName() {
    var resolver = new BusinessEntityResolver(new JsonSymbols() {
      @Override
      public PropertyType getTypeOfEntityProperty(String path) {
        assertFalse(path.contains(":") || path.contains("@"), path);
        return super.getTypeOfEntityProperty(path);
      }
    });
    assertEquals(List.of(field(AUTHOR_REF)), resolver.resolveMembers(node(BOOK), List.of("author:identifier")));
    assertEquals(List.of(field(RANK)), resolver.resolveMembers(node(BOOK), List.of("id@rank")));
  }

  @Test
  void theContextAndFieldAreEnoughToRecoverADirectProperty() {
    var symbols = new JsonSymbols();
    var resolver = new BusinessEntityResolver(symbols);
    var ids = new FieldReference(node(BOOK), field(BOOK_ID));
    var entity = new EntityReference(List.of("books"), List.of("id"));
    assertEquals(List.of(entity), resolver.toEntityReferences(ids));
    assertEquals(ids, resolver.toFieldReference(entity));
  }

  @Test
  void inverseLookupsDistinguishTheStoredIdentifierFromTheTarget() {
    var symbols = new JsonSymbols();
    var resolver = new BusinessEntityResolver(symbols);
    var source = new FieldReference(node(BOOK), field(AUTHOR_REF));
    var entity = new EntityReference(List.of("books"), List.of("author:identifier"));
    assertEquals(List.of(entity), resolver.toEntityReferences(source));
    assertEquals(source, resolver.toFieldReference(entity));
    assertEquals(node(AUTHOR), resolver.toFieldReference(
        new EntityReference(List.of("books"), List.of("author"))).target().getLast());
    assertTrue(resolver.toEntityReferences(new FieldReference(node(BOOK), node(AUTHOR))).isEmpty());
  }

  @Test
  void aMalformedPathReturnedByTheResolverIsAConfigurationError() {
    var symbols = new JsonSymbols() {
      @Override
      public List<String> getEntityNotationsOfField(String id) {
        return List.of("notice..books");
      }
    };
    var resolver = new BusinessEntityResolver(symbols);
    var invalid = assertThrows(TranslatorConfigurationException.class,
        () -> resolver.toEntityReferences(new FieldReference(node(BOOK), field(BOOK_ID))));
    assertEquals(TranslatorConfigurationException.ErrorCode.INVALID_ENTITY_DECLARATION, invalid.getErrorCode());
    assertTrue(invalid.getMessage().contains("notice..books"));
  }

  @Test
  void anInconsistentInverseLookupReportsTheConflictingProperty() {
    var symbols = new JsonSymbols() {
      public List<String> getEntityNotationsOfField(String id) {
        return List.of("notice.authors.name");
      }
    };
    var resolver = new BusinessEntityResolver(symbols);
    var invalid = assertThrows(TranslatorConfigurationException.class,
        () -> resolver.toEntityReferences(new FieldReference(node(BOOK), field(BOOK_ID))));
    assertTrue(invalid.getMessage().contains("notice.authors.name"));
    assertTrue(invalid.getMessage().contains(BOOK_ID));
  }

  @Test
  void internalPropertiesAreAvailableToTheResolverButNeverSpelledInEfx() throws Exception {
    var symbols = new JsonSymbols() {
      @Override
      public List<String> getEntityNotationsOfField(String id) {
        return BOOK_ID.equals(id) ? List.of("notice.books._privacy_title_", "notice.books._internal_")
            : super.getEntityNotationsOfField(id);
      }

      @Override
      public List<String> getPropertiesOfEntity(String id) {
        return "Book".equals(id) ? List.of("_privacy_title_", "_internal_") : super.getPropertiesOfEntity(id);
      }

      @Override
      public DataElement getDataElementOfEntityProperty(String path) {
        return path.startsWith("notice.books._") ? new DataElement(BOOK_ID, DataElement.Kind.FIELD)
            : super.getDataElementOfEntityProperty(path);
      }

      @Override
      public PropertyType getTypeOfEntityProperty(String path) {
        return path.startsWith("notice.books._") ? new PropertyType("id", null)
            : super.getTypeOfEntityProperty(path);
      }
    };
    var dependencies = new SdkCorpusDependencyFactory(symbols);
    for (var member : List.of("_privacy_title_", "_internal_")) {
      assertThrows(SymbolResolutionException.class, () -> EfxTranslator.translateExpression(
          dependencies, VERSION, "WITH notice.books SELECT ." + member));
    }
    var rewritten = EfxTranslator.rewriteExpression(dependencies, VERSION,
        "WITH ND-Book SELECT BT-1-Book", Notation.ENTITY);
    assertTrue(rewritten.contains("BT-1-Book"), rewritten);
    assertFalse(rewritten.contains("_privacy_") || rewritten.contains("_internal_"), rewritten);
  }

  @Test
  void referenceNavigationAndDependencyExtractionUseDeclaredKeys() throws Exception {
    var symbols = new JsonSymbols();
    var entity = new EntityReference(List.of("books"), List.of("author", "name"));
    var resolver = new BusinessEntityResolver(symbols);
    var route = resolver.toFieldReference(entity);
    assertEquals(List.of(field(AUTHOR_REF), field(NAME)), route.target());
    assertEquals(AUTHOR_ID, resolver.referenceFrom(field(AUTHOR_REF), field(NAME)).identifierField());
    assertEquals(entity, resolver.toEntityReferences(route).getFirst());
    var dependencies = new EfxComputeDependencyExtractor(symbols, null)
        .extractDependencies("WITH notice.books SELECT .author.name");
    assertTrue(dependencies.containsAll(Set.of(BOOK, AUTHOR_REF, AUTHOR, AUTHOR_ID, NAME)), dependencies.toString());
  }

  @Test
  void polymorphicCompositionUsesTheLocalIdAndTheInheritedMembers() {
    var resolver = new BusinessEntityResolver(new JsonSymbols());
    var entity = new EntityReference(List.of("featuredAuthors"), List.of("name"));
    var route = resolver.toFieldReference(entity);
    assertEquals(List.of(field(FEATURED_ID), field(NAME)), route.target());
    assertEquals(AUTHOR_ID, resolver.referenceFrom(field(FEATURED_ID), field(NAME)).identifierField());
    assertEquals(entity, resolver.toEntityReferences(route).getFirst());
  }

  @Test
  void aReferenceToAnotherAuthorDoesNotSupplyTheFeaturedAuthorsInheritedName() {
    var resolver = new BusinessEntityResolver(new JsonSymbols());
    var owner = List.of("featuredAuthors");
    var inherited = new EntityReference(owner, List.of("name"));
    var mentor = new EntityReference(owner, List.of("mentor", "name"));
    assertEquals(List.of(field(FEATURED_ID), field(NAME)), resolver.toFieldReference(inherited).target());
    var route = resolver.toFieldReference(mentor);
    assertEquals(List.of(field(MENTOR_ID), field(NAME)), route.target());
    assertEquals(mentor, resolver.toEntityReferences(route).getFirst());
    assertEquals(List.of(field(MENTOR_ID)),
        resolver.toFieldReference(new EntityReference(owner, List.of("mentor:identifier"))).target());
  }

  @Test
  void theSupertypeReferenceUsesItsReservedNameWithoutEnumeratingProperties() {
    var resolver = new BusinessEntityResolver(new JsonSymbols() {
      @Override
      public List<String> getPropertiesOfEntity(String entity) {
        throw new AssertionError("Unexpected property enumeration for " + entity);
      }
    });
    assertEquals(List.of(field(FEATURED_ID)), resolver.resolveMembers(node(FEATURED), List.of(":identifier")));
  }

  @Test
  void theReservedReferenceMustTargetTheImmediateSupertype() {
    var resolver = new BusinessEntityResolver(new JsonSymbols() {
      @Override
      public PropertyType getTypeOfEntityProperty(String path) {
        return "notice.featuredAuthors._self_".equals(path)
            ? new PropertyType("id-ref", "Book") : super.getTypeOfEntityProperty(path);
      }
    });
    var stored = new EntityReference(List.of("featuredAuthors"), List.of(":identifier"));
    var error = assertThrows(TranslatorConfigurationException.class, () -> resolver.toFieldReference(stored));
    assertTrue(error.getMessage().contains("notice.featuredAuthors._self_"), error.getMessage());
  }

  @Test
  void aCustomResolverCanProvideTheTargetFieldDirectly() {
    var symbols = new JsonSymbols() {
      @Override
      public String getIdentifierFieldOfTargetEntity(String entity) {
        return "Author".equals(entity) ? AUTHOR_ID : super.getIdentifierFieldOfTargetEntity(entity);
      }

      @Override
      public String getIdentifierFieldOfEntity(String entity) {
        assertNotEquals("Author", entity, "The resolver already supplied the matching field");
        return super.getIdentifierFieldOfEntity(entity);
      }
    };
    assertEquals(FEATURED_ID, symbols.getIdentifierFieldOfTargetEntity("FeaturedAuthor"));
    var resolver = new BusinessEntityResolver(symbols);
    assertEquals(List.of(field(AUTHOR_REF), field(NAME)), resolver.toFieldReference(
        new EntityReference(List.of("books"), List.of("author", "name"))).target());
    assertEquals(Optional.of(AUTHOR_ID), resolver.findInstanceIdentifier(AUTHOR));
  }

  @Test
  void readingTheStoredIdentifierDoesNotRequireATargetField() {
    var resolver = new BusinessEntityResolver(new JsonSymbols() {
      @Override
      public String getIdentifierFieldOfTargetEntity(String entity) {
        return null;
      }
    });
    assertEquals(List.of(field(AUTHOR_REF)), resolver.toFieldReference(
        new EntityReference(List.of("books"), List.of("author:identifier"))).target());
    assertThrows(SymbolResolutionException.class, () -> resolver.toFieldReference(
        new EntityReference(List.of("books"), List.of("author", "name"))));
  }

  @Test
  void aResolverOverrideCannotIdentifyAnAuthorWithTheBookId() {
    var resolver = new BusinessEntityResolver(new JsonSymbols() {
      @Override
      public String getIdentifierFieldOfTargetEntity(String entity) {
        return "Author".equals(entity) ? BOOK_ID : super.getIdentifierFieldOfTargetEntity(entity);
      }
    });
    assertTrue(resolver.findInstanceIdentifier(AUTHOR).isEmpty());
    assertThrows(SymbolResolutionException.class,
        () -> resolver.resolveArrows(List.of(field(AUTHOR_REF), field(NAME))));
  }

  @Test
  void anIdentifierOnAnotherNodeCannotIdentifyTheReferencedEntity() {
    var symbols = new JsonSymbols() {
      @Override
      public String getIdentifierFieldOfEntity(String id) {
        return "Author".equals(id) ? BOOK_ID : super.getIdentifierFieldOfEntity(id);
      }
    };
    var resolver = new BusinessEntityResolver(symbols);
    assertThrows(SymbolResolutionException.class,
        () -> resolver.resolveArrows(List.of(field(AUTHOR_REF), field(NAME))));
    assertThrows(SymbolResolutionException.class, () -> resolver.toFieldReference(
        new EntityReference(List.of("books"), List.of("author", "name"))));
    assertEquals(List.of(field(AUTHOR_REF)), resolver.toFieldReference(
        new EntityReference(List.of("books"), List.of("author:identifier"))).target());
  }

  @Test
  void selectingByKeyUsesTheTypeOfTheStoredFieldInBothNotations() {
    var symbols = new JsonSymbols() {
      @Override
      public String getTypeOfField(String id) {
        return AUTHOR_REF.equals(id) || FEATURED_ID.equals(id) ? "text" : super.getTypeOfField(id);
      }
    };
    var resolver = new BusinessEntityResolver(symbols);
    for (var entry : Map.of(AUTHOR_REF, List.of("books", "author:identifier"),
        FEATURED_ID, List.of("featuredAuthors:identifier")).entrySet()) {
      var subject = field(entry.getKey());
      var path = entry.getValue();
      assertEquals(List.of(subject), resolver.toFieldReference(new EntityReference(List.of(), path)).target());
      var error = assertThrows(SymbolResolutionException.class, () -> resolver.resolveKeyField(subject));
      assertEquals(SymbolResolutionException.ErrorCode.NO_INSTANCE_IDENTIFIER, error.getErrorCode());
    }
  }

  @Test
  void selectingTheIdentifierDoesNotRequireATargetNode() {
    var symbols = new JsonSymbols() {
      @Override
      public String getLookupNodeOfEntityProperty(String path) {
        return "notice.books.author".equals(path) ? null : super.getLookupNodeOfEntityProperty(path);
      }
    };
    var resolver = new BusinessEntityResolver(symbols);
    var stored = new EntityReference(List.of("books"), List.of("author:identifier"));
    var route = resolver.toFieldReference(stored);
    assertEquals(List.of(field(AUTHOR_REF)), route.target());
    assertEquals(stored, resolver.toEntityReferences(route).getFirst());
    assertThrows(SymbolResolutionException.class,
        () -> resolver.toFieldReference(new EntityReference(List.of("books"), List.of("author"))));
  }

  @Test
  void theSupertypeReferenceNameIsNotAnEfxMember() {
    var resolver = new BusinessEntityResolver(new JsonSymbols());
    var stored = new EntityReference(List.of("featuredAuthors"), List.of(":identifier"));
    assertEquals(FEATURED_ID, resolver.toFieldReference(stored).target().getLast().id());
    assertThrows(SymbolResolutionException.class,
        () -> resolver.toFieldReference(new EntityReference(List.of("featuredAuthors"), List.of("_self_"))));
    assertThrows(SymbolResolutionException.class,
        () -> resolver.toFieldReference(new EntityReference(List.of("featuredAuthors"), List.of("_self_:identifier"))));
  }

  @Test
  void theGeneratorReceivesTheApplicationsAddressesForEachReferenceStep() throws Exception {
    var symbols = new JsonSymbols() {
      @Override
      public PathExpression getRelativePathOfNode(String id, String context) {
        if (AUTHOR_REF.equals(context)) {
          assertEquals(ROOT, id);
        }
        if (AUTHOR.equals(id)) {
          assertEquals(ROOT, context);
          return new NodePath("@['writers'][*]");
        }
        return super.getRelativePathOfNode(id, context);
      }
    };
    var dependencies = new SdkCorpusDependencyFactory(symbols) {
      @Override
      public ScriptGenerator createScriptGenerator(String version, String qualifier, TranslatorOptions options) {
        var delegate = super.createScriptGenerator(version, qualifier, options);
        return (ScriptGenerator) Proxy.newProxyInstance(ScriptGenerator.class.getClassLoader(),
            new Class<?>[] {ScriptGenerator.class}, (proxy, method, args) -> {
              if (method.getName().equals("composeSelection")) {
                return "select(" + ((PathExpression) args[0]).getScript() + ", "
                    + ((PathExpression) args[1]).getScript() + ")";
              }
              if (method.getName().equals("joinPaths")) {
                var base = (PathExpression) args[0];
                var member = (PathExpression) args[1];
                return Expression.instantiate("member(" + base.getScript() + ", " + member.getScript() + ")",
                    member.getClass());
              }
              return method.invoke(delegate, args);
            });
      }
    };
    String entity = "WITH notice.books SELECT .author.name";
    String ids = "WITH ND-Book SELECT BT-3-Book -> BT-4-Author";
    var compiled = EfxTranslator.translateExpression(dependencies, VERSION, entity);
    assertEquals(compiled, EfxTranslator.translateExpression(dependencies, VERSION, ids));
    // The generator joins the selected writer-ref with the lookup from that
    // occurrence. The resolver uses @ to address the current item.
    assertEquals("select($['library'][*], member(member(@['writer-ref'], (for $__key in @/normalize-space(text())"
        + " return member($, @['writers'][*])[$__key = @['writer-id']/normalize-space(text())])), @['print-name']))", compiled);
  }

  @Test
  void resolutionBelongsToTheCurrentExpression() {
    var symbols = new JsonSymbols();
    var scope = new EfxReferenceResolver(symbols);
    assertSame(scope.resolver(), scope.resolver());
    assertNotSame(scope.resolver(), new EfxReferenceResolver(symbols).resolver());
  }

  @Test
  void aMissingParentCannotSilentlyRemoveAGroupDependency() {
    var symbols = new JsonSymbols() {
      @Override
      public String getParentNodeOfNode(String id) {
        return BOOK.equals(id) ? null : super.getParentNodeOfNode(id);
      }
    };
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    for (var selection : List.of("ND-Book", "BT-1-Book")) {
      var failure = assertThrows(TranslatorConfigurationException.class,
          () -> extractor.extractDependencies("WITH ND-Root SELECT " + selection));
      assertEquals(TranslatorConfigurationException.ErrorCode.INVALID_ENTITY_DECLARATION, failure.getErrorCode());
      assertTrue(failure.getMessage().contains(BOOK));
    }
  }

  @Test
  void existingResolversIdentifyTheirAttributeWithoutImplementingANewMethod() {
    var symbols = new JsonSymbols();
    assertEquals(RANK, symbols.getAttributeFieldIdOfField(BOOK_ID, "rank"));
    assertNull(symbols.getAttributeFieldIdOfField(BOOK_ID, "other"));
    assertNull(symbols.getAttributeFieldIdOfField(NAME, "rank"));
    var unknown = assertThrows(SymbolResolutionException.class,
        () -> symbols.getAttributeFieldIdOfField("BT-999-Unknown", "rank"));
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, unknown.getErrorCode());
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    assertEquals(Set.of(BOOK, RANK), extractor.extractDependencies("WITH ND-Root COMPUTE BT-1-Book@rank + 1"));
    assertEquals(Set.of(BOOK, BOOK_ID), extractor.extractDependencies("WITH ND-Root SELECT BT-1-Book@other"));
  }

  @Test
  void keepAttributeIdWhenTheResolverCannotFindItByName() throws Exception {
    var symbols = new JsonSymbols() {
      @Override
      public String getAttributeFieldIdOfField(String id) {
        return null;
      }
    };
    var dependencies = new SdkCorpusDependencyFactory(symbols);
    var extractor = new EfxComputeDependencyExtractor(symbols, ThrowingErrorListener.INSTANCE);
    String ids = "WITH BT-1-Book COMPUTE BT-1-Book-Rank + 1";
    String entity = EfxTranslator.rewriteExpression(dependencies, VERSION, ids, Notation.ENTITY);
    assertEquals("WITH Book.id COMPUTE BT-1-Book-Rank + 1", entity);
    assertEquals(ids, EfxTranslator.rewriteExpression(dependencies, VERSION, entity, Notation.FIELD));
    assertEquals(EfxTranslator.translateExpression(dependencies, VERSION, ids),
        EfxTranslator.translateExpression(dependencies, VERSION, entity));
    assertEquals(extractor.extractDependencies(ids), extractor.extractDependencies(entity));
  }

  @Test
  void numericAttributeKeepsItsBindingThroughBothNotations() throws Exception {
    var symbols = new JsonSymbols();
    var dependencies = new SdkCorpusDependencyFactory(symbols);
    String ids = "WITH BT-1-Book COMPUTE BT-1-Book-Rank + 1";
    String entity = "WITH Book.id COMPUTE @rank + 1";
    assertEquals(entity, EfxTranslator.rewriteExpression(dependencies, VERSION, ids, Notation.ENTITY));
    assertEquals(EfxTranslator.translateExpression(dependencies, VERSION, ids),
        EfxTranslator.translateExpression(dependencies, VERSION, entity));
    String canonical = EfxTranslator.rewriteExpression(dependencies, VERSION, entity, Notation.FIELD);
    assertEquals("WITH BT-1-Book COMPUTE @rank + 1", canonical);
    assertEquals(entity, EfxTranslator.rewriteExpression(dependencies, VERSION, canonical, Notation.ENTITY));
    assertTrue(new EfxComputeDependencyExtractor(symbols, null).extractDependencies(entity).contains(RANK));
  }

  @Test
  void fieldNotationCanTranslateAndExtractDependenciesWithoutEntityMetadata() throws Exception {
    var symbols = new JsonSymbols() {
      @Override
      public PropertyType getTypeOfEntityProperty(String path) {
        throw new AssertionError("Unexpected entity metadata lookup for " + path);
      }
    };
    String source = "WITH ND-Book SELECT BT-1-Book";
    assertEquals("($['library'][*])/(@['book-number'])", EfxTranslator.translateExpression(
        new SdkCorpusDependencyFactory(symbols), VERSION, source));
    assertTrue(new EfxComputeDependencyExtractor(symbols, null).extractDependencies(source).contains(BOOK_ID));
  }

  @Test
  void theResolverDeterminesTheKindEvenOutsideTheComposition() {
    var symbols = new JsonSymbols() {
      @Override
      public DataElement getDataElement(String id) {
        return switch (id) {
          case "ND-Outside" -> field(id);
          case "BT-1-Outside" -> node(id);
          default -> super.getDataElement(id);
        };
      }
    };
    var scope = new EfxReferenceResolver(symbols);
    assertEquals(field("ND-Outside"), scope.identifier(
        new org.antlr.v4.runtime.CommonToken(EfxLexer.DataElementId, "ND-Outside")));
    assertEquals(node("BT-1-Outside"), scope.identifier(
        new org.antlr.v4.runtime.CommonToken(EfxLexer.DataElementId, "BT-1-Outside")));
  }

  @Test
  void theNodeTableDeterminesTheKindOfAnEntityBinding() throws Exception {
    var dependencies = new SdkCorpusDependencyFactory(new JsonSymbols());
    assertEquals("($)/($['writers'][*])", EfxTranslator.translateExpression(dependencies, VERSION,
        "WITH ND-Root SELECT notice.authors"));
  }

  @Test
  void wideningAReadToTheNoticeRequiresEvidenceOfTheTargetLayout() {
    assertFalse(new BusinessEntityResolver(new JsonSymbols()).canReadFromNotice(field(BOOK_ID), field(AUTHOR_ID)));
  }

  @Test
  void aResolverCanSupplyStructureWithoutSupplyingAnyTargetLanguagePaths() {
    var symbols = new JsonSymbols() {
      @Override
      public Optional<List<Integer>> getSequenceOrder(DataElement element) {
        return switch (element.id()) {
          case ROOT -> Optional.of(List.of());
          case BOOK, BOOK_ID, AUTHOR_ID -> Optional.of(List.of(1));
          case AUTHOR -> Optional.of(List.of(2));
          default -> Optional.empty();
        };
      }

      @Override
      public PathExpression getAbsolutePathOfNode(String id) { throw new AssertionError(id); }

      @Override
      public PathExpression getAbsolutePathOfField(String id) { throw new AssertionError(id); }
    };
    var resolver = new BusinessEntityResolver(symbols);
    assertTrue(resolver.canReadFromNotice(field(BOOK_ID), field(AUTHOR_ID)));
    assertFalse(resolver.canReadFromNotice(field(BOOK_ID), field(BOOK_ID)));
    assertFalse(resolver.canReadFromNotice(field(BOOK_ID), field(NAME)));
  }

  @Test
  void invalidParentDeclarationsIdentifyTheOffendingSymbol() {
    var cyclicType = new JsonSymbols() {
      public String getBaseEntity(String id) { return "Book".equals(id) ? id : null; }
    };
    assertTrue(assertThrows(TranslatorConfigurationException.class,
        () -> new BusinessEntityResolver(cyclicType).resolveAnchor("Book", List.of())).getMessage().contains("Book"));

    var cyclicNode = new JsonSymbols() {
      public String getParentNodeOfNode(String id) {
        return BOOK.equals(id) ? AUTHOR : AUTHOR.equals(id) ? BOOK : super.getParentNodeOfNode(id);
      }
    };
    assertTrue(assertThrows(TranslatorConfigurationException.class,
        () -> new BusinessEntityResolver(cyclicNode).toFieldReference(
            new EntityReference(List.of(), List.of("books", "author", "name")))).getMessage().contains("Cyclic"));

    var danglingParent = new JsonSymbols() {
      public String getParentNodeOfNode(String id) {
        return AUTHOR.equals(id) ? "MissingParent" : super.getParentNodeOfNode(id);
      }
    };
    String message = assertThrows(TranslatorConfigurationException.class,
        () -> new BusinessEntityResolver(danglingParent).toFieldReference(
            new EntityReference(List.of(), List.of("books", "author", "name")))).getMessage();
    assertTrue(message.contains(AUTHOR) && message.contains("MissingParent"), message);
  }

  @Test
  void unknownTypesAndExpandedLookupEntriesAreDiagnosed() {
    var resolver = new BusinessEntityResolver(new JsonSymbols());
    var unknown = assertThrows(SymbolResolutionException.class, () -> resolver.resolveAnchor("Missing", List.of()));
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, unknown.getErrorCode());
    var unknownRole = assertThrows(SymbolResolutionException.class,
        () -> resolver.resolveTypeFilter(AUTHOR, List.of("authors"), null, "Missing"));
    assertEquals(SymbolResolutionException.ErrorCode.UNKNOWN_SYMBOL, unknownRole.getErrorCode());

    var expanded = new JsonSymbols() {
      public PropertyType getTypeOfEntityProperty(String path) {
        return "notice.books.author.name".equals(path)
            ? new PropertyType("text", null) : super.getTypeOfEntityProperty(path);
      }
    };
    var invalid = assertThrows(TranslatorConfigurationException.class,
        () -> new BusinessEntityResolver(expanded).toFieldReference(
            new EntityReference(List.of("books"), List.of("author", "name"))));
    assertTrue(invalid.getMessage().contains("notice.books.author.name"));
  }

  /** Only operations used in these selections have an address. Unrelated requests fail the test. */
  private static class JsonSymbols implements SymbolResolver {
    public DataElement getDataElement(String id) {
      if (FIELDS.containsKey(id)) { return field(id); }
      if (ROOT.equals(id) || AUTHOR.equals(id) || BOOK.equals(id) || FEATURED.equals(id)) { return node(id); }
      throw SymbolResolutionException.unknownSymbol(id);
    }

    public DataElement getDataElementOfEntityProperty(String path) {
      if (MEMBERS.containsKey(path)) {
        return field(MEMBERS.get(path));
      }
      return ENTITIES.containsKey(path) ? node(TYPES.get(ENTITIES.get(path)).anchor()) : null;
    }
    public String getLookupNodeOfEntityProperty(String path) {
      return LOOKUPS.get(path);
    }
    public List<String> getEntityNotationsOfField(String id) {
      return MEMBERS.entrySet().stream().filter(e -> e.getValue().equals(id)).map(Map.Entry::getKey).sorted().toList();
    }
    public List<String> getEntityNotationsOfNode(String id) {
      return ENTITIES.keySet().stream().filter(path -> MEMBERS.containsKey(path)
          ? id.equals(this.getLookupNodeOfEntityProperty(path))
          : node(id).equals(this.getDataElementOfEntityProperty(path))).sorted().toList();
    }
    public PropertyType getTypeOfEntityProperty(String path) {
      var dataType = MEMBERS.containsKey(path) ? FIELDS.get(MEMBERS.get(path)).type() : null;
      var entityType = ENTITIES.get(path);
      return dataType == null && entityType == null ? null : new PropertyType(dataType, entityType);
    }
    private Type type(String id) {
      var type = TYPES.get(id);
      if (type == null) {
        throw SymbolResolutionException.unknownSymbol(id);
      }
      return type;
    }
    public String getBaseEntity(String id) {
      this.type(id);
      return "FeaturedAuthor".equals(id) ? "Author" : null;
    }
    public String getAnchorNodeOfEntity(String id) { return this.type(id).anchor(); }
    public String getIdentifierFieldOfEntity(String id) { return this.type(id).key(); }
    public List<String> getPropertiesOfEntity(String id) { return this.type(id).properties(); }
    public String getDeclaringEntityOfEntityProperty(String id, String name) {
      if ("FeaturedAuthor".equals(id) && "name".equals(name)) { return "Author"; }
      return this.getPropertiesOfEntity(id).contains(name) ? id : null;
    }
    public String getParentNodeOfNode(String id) {
      if (AUTHOR.equals(id) || BOOK.equals(id) || FEATURED.equals(id)) { return ROOT; }
      if (ROOT.equals(id)) { return null; }
      throw SymbolResolutionException.unknownSymbol(id);
    }
    public String getRootNodeId() { return ROOT; }
    public PathExpression getRootPath() { return new NodePath("$"); }
    public String getParentNodeOfField(String id) { return FIELDS.get(id).parentId(); }
    public String getTypeOfField(String id) { return FIELDS.get(id).type(); }
    public boolean isAttributeField(String id) { return FIELDS.get(id).attributeOf() != null; }
    public boolean isFieldRepeatableFromContext(String id, String context) { return false; }
    public boolean isNodeRepeatableFromContext(String id, String context) {
      return !ROOT.equals(id) && !id.equals(context);
    }
    public PathExpression getAbsolutePathOfNode(String id) {
      return new NodePath(Map.of(ROOT, "$", BOOK, "$['library'][*]", AUTHOR, "$['writers'][*]",
          FEATURED, "$['featured'][*]").get(id));
    }
    public PathExpression getRelativePathOfNode(String id, String context) {
      return this.getAbsolutePathOfNode(id);
    }
    public PathExpression getAbsolutePathOfField(String id) {
      if (RANK.equals(id)) {
        return new NumericPath("$['library'][*]['book-rank']");
      }
      return new StringPath(this.getAbsolutePathOfNode(FIELDS.get(id).parentId()).getScript() + this.member(id));
    }
    public PathExpression getRelativePathOfField(String id, String context) {
      if (context == null || context.isEmpty()) {
        return this.getAbsolutePathOfField(id);
      }
      if (id.equals(context)) {
        return Expression.instantiate("@", this.getAbsolutePathOfField(id).getClass());
      }
      if (RANK.equals(id)) {
        assertEquals(BOOK_ID, context);
        return new NumericPath("@['book-rank']");
      }
      assertEquals(FIELDS.get(id).parentId(), context);
      return new StringPath("@" + this.member(id));
    }

    private String member(String id) {
      return Map.of(BOOK_ID, "['book-number']", AUTHOR_REF, "['writer-ref']",
          AUTHOR_ID, "['writer-id']", NAME, "['print-name']", FEATURED_ID, "['featured-id']",
          MENTOR_ID, "['mentor-id']").get(id);
    }
    public String getPrivacyCodeOfField(String id) { return null; }
    public String getWithholdingConditionOfField(String id) { return null; }
    public String getFieldIdOfAttributeField(String id) { return FIELDS.get(id).attributeOf(); }
    public String getDateFieldIdOfTimeField(String id) { return null; }
    public String getTimeFieldIdOfDateField(String id) { return null; }
    public String getAttributeFieldIdOfField(String id) {
      if (!FIELDS.containsKey(id)) {
        throw SymbolResolutionException.unknownSymbol(id);
      }
      return BOOK_ID.equals(id) ? RANK : null;
    }
    public String getAttributeNameOfAttributeField(String id) { return FIELDS.get(id).attributeName(); }
    public String getRootCodelistOfField(String id) { throw new AssertionError(id); }
    public List<String> expandCodelist(String id) { throw new AssertionError(id); }
    public List<SdkNoticeSubtype> getAllNoticeSubtypes() { return List.of(); }
    public String getPrivacySettingOfField(String id, PrivacySetting setting) { throw new AssertionError(id); }
    public String getPrivacyMask(String id) { throw new AssertionError(id); }
    public String getAttributeFieldCodelistIdOfDataType(String id) { throw new AssertionError(id); }
    @SuppressWarnings("removal")
    public PathExpression getAbsolutePathOfFieldWithoutTheAttribute(String id) { throw new AssertionError(id); }
    @SuppressWarnings("removal")
    public PathExpression getRelativePathOfField(String id, PathExpression context) { throw new AssertionError(id); }
    @SuppressWarnings("removal")
    public PathExpression getRelativePathOfNode(String id, PathExpression context) { throw new AssertionError(id); }
    @SuppressWarnings("removal")
    public PathExpression getRelativePath(PathExpression path, PathExpression context) { throw new AssertionError(path); }
  }
}
